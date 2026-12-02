"""Unit tests for platform/uos-updater.py: release lookup by sha, unknown installers, version guard, status JSON."""
import importlib.util, json, pathlib, unittest

SRC = pathlib.Path(__file__).resolve().parents[2] / 'src/main/resources/org/apache/cloudstack/unifios/assets/platform/uos-updater.py'
spec = importlib.util.spec_from_file_location('uos_updater', SRC)
U = importlib.util.module_from_spec(spec)
spec.loader.exec_module(U)
P = U.PREFIX
SHA_NEW, SHA_OLD = 'a' * 64, 'b' * 64
RELS = [{'version': '5.1.43', 'sha256': SHA_NEW, 'url': 'u1'}, {'version': '5.1.40', 'sha256': SHA_OLD, 'url': 'u0'}]


def sts(version='5.1.42', ann=None):
    img = f'localhost:30500/uosserver:{version}'
    return {'metadata': {'namespace': 'uos-acme', 'name': 'uos', 'annotations': dict(ann or {})},
            'spec': {'template': {'spec': {'initContainers': [{'name': 'seed', 'image': img}],
                                           'containers': [{'name': 'uos', 'image': img}, {'name': 'supervisor', 'image': img}]}}}}


class Fake(unittest.TestCase):
    def setUp(self):
        self.patches, self.imported, self.present, self.fail_import = [], [], set(), None
        U._failed.clear()
        self._orig = (U.patch_sts, U.image_present, U.ensure_image)
        U.patch_sts = lambda ns, name, body, strategic=False: self.patches.append((body, strategic))
        U.image_present = lambda tag: tag in self.present

        def ensure(rel):
            if self.fail_import:
                raise RuntimeError(self.fail_import)
            self.imported.append(rel['version'])
            self.present.add(rel['version'])
        U.ensure_image = ensure

    def tearDown(self):
        U.patch_sts, U.image_present, U.ensure_image = self._orig

    def statuses(self):
        out = []
        for body, _ in self.patches:
            a = body.get('metadata', {}).get('annotations', {})
            if P + 'update-status' in a:
                out.append(json.loads(a[P + 'update-status']))
        return out


class ReleaseLookup(Fake):
    def test_console_request_matched_by_sha_rolls_the_statefulset(self):
        s = sts(ann={P + 'update-sha256': SHA_NEW})
        U.reconcile(s, RELS)
        self.assertEqual(['5.1.43'], self.imported)
        phases = [x['phase'] for x in self.statuses()]
        self.assertEqual(['requested', 'importing', 'rolled'], phases)
        last = self.statuses()[-1]
        self.assertEqual(('5.1.43', '5.1.42', 'console'), (last['version'], last['from'], last['source']))
        roll = [b for b, strat in self.patches if strat][0]
        c = roll['spec']['template']['spec']['containers']
        self.assertTrue(all(x['image'] == 'localhost:30500/uosserver:5.1.43' for x in c))
        self.assertEqual([{'name': 'APP_VERSION', 'value': '5.1.43'}], c[0]['env'])
        self.assertNotIn('env', c[1])
        # the request annotation is cleared in the same patch that sets the version
        first = self.patches[0][0]['metadata']['annotations']
        self.assertIsNone(first[P + 'update-sha256'])
        self.assertEqual('5.1.43', first[P + 'version'])

    def test_image_already_in_registry_skips_importing(self):
        self.present.add('5.1.43')
        U.reconcile(sts(ann={P + 'update-sha256': SHA_NEW}), RELS)
        self.assertEqual([], self.imported)
        self.assertEqual(['requested', 'rolled'], [x['phase'] for x in self.statuses()])


class Rejections(Fake):
    def test_unknown_installer_is_rejected_and_cleared(self):
        U.reconcile(sts(ann={P + 'update-sha256': 'c' * 64}), RELS)
        self.assertEqual([], self.imported)
        self.assertEqual(1, len(self.patches))
        a = self.patches[0][0]['metadata']['annotations']
        st = json.loads(a[P + 'update-status'])
        self.assertEqual(('rejected', 'console'), (st['phase'], st['source']))
        self.assertIn('unknown installer cccccccccccc', st['detail'])
        self.assertIsNone(a[P + 'update-sha256'])
        self.assertFalse(any(strat for _, strat in self.patches))  # never touched the pod template

    def test_lower_version_is_rejected_for_console_and_admin(self):
        U.reconcile(sts(ann={P + 'update-sha256': SHA_OLD}), RELS)
        st = self.statuses()[0]
        self.assertEqual(('rejected', 'console', '5.1.40', '5.1.42'), (st['phase'], st['source'], st['version'], st['from']))
        self.assertIn('lower than the running 5.1.42', st['detail'])
        self.patches.clear()
        s = sts(ann={P + 'version': '5.1.40'})
        U.reconcile(s, RELS)
        self.assertEqual('rejected', self.statuses()[0]['phase'])
        self.assertEqual('admin', self.statuses()[0]['source'])
        n = len(self.patches)
        U.reconcile(s, RELS)  # same rejection again writes nothing
        self.assertEqual(n, len(self.patches))
        self.assertEqual([], self.imported)

    def test_failed_import_is_reported_and_not_retried_at_once(self):
        self.fail_import = 'installer sha256 mismatch for 5.1.43'
        s = sts(ann={P + 'version': '5.1.43'})
        U.reconcile(s, RELS)
        self.assertEqual(['importing', 'failed'], [x['phase'] for x in self.statuses()])
        self.assertIn('sha256 mismatch', self.statuses()[-1]['detail'])
        n = len(self.patches)
        U.reconcile(s, RELS)
        self.assertEqual(n, len(self.patches))

    def test_unpublished_version_fails_without_touching_the_pod(self):
        U.reconcile(sts(ann={P + 'version': '9.9.9'}), RELS)
        self.assertEqual('failed', self.statuses()[0]['phase'])
        self.assertFalse(any(strat for _, strat in self.patches))


class Quiet(Fake):
    def test_steady_state_writes_nothing(self):
        self.present.add('5.1.42')
        U.reconcile(sts(ann={P + 'version': '5.1.42'}), RELS + [{'version': '5.1.42', 'sha256': 'd' * 64, 'url': 'x'}])
        self.assertEqual([], self.patches)

    def test_admin_version_change_is_source_admin(self):
        self.present.add('5.1.43')
        U.reconcile(sts(ann={P + 'version': '5.1.43'}), RELS)
        self.assertEqual(['rolled'], [x['phase'] for x in self.statuses()])
        self.assertEqual('admin', self.statuses()[0]['source'])


class Helpers(unittest.TestCase):
    def test_status_json_shape(self):
        d = json.loads(U.status_json('rolled', '5.1.43', '5.1.42', 'console', 'x'))
        self.assertEqual({'phase', 'version', 'from', 'source', 'at', 'detail'}, set(d))
        self.assertRegex(d['at'], r'^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ$')

    def test_version_key(self):
        self.assertLess(U.version_key('5.1.9'), U.version_key('5.1.10'))
        self.assertEqual((5, 1, 43), U.version_key('v5.1.43'))
        self.assertIsNone(U.version_key('latest'))

    def test_running_version_from_image_tag(self):
        self.assertEqual('5.1.42', U.running_version(sts()['spec']['template']['spec']))


if __name__ == '__main__':
    unittest.main()
