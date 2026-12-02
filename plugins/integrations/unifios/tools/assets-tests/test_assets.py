"""Structure checks for the cluster assets: JSON/YAML validity, RBAC contract, ingress rules, apply script.
Needs PyYAML:  uv run --with pyyaml python -m unittest discover -s tools/assets-tests -v"""
import json, os, pathlib, re, shutil, stat, subprocess, tempfile, unittest

import yaml

A = pathlib.Path(__file__).resolve().parents[2] / 'src/main/resources/org/apache/cloudstack/unifios/assets'
PLATFORM = A / 'platform'


def load_all(name):
    return [d for d in yaml.safe_load_all((PLATFORM / name).read_text()) if d]


class BootstrapRbac(unittest.TestCase):
    items = json.loads((A / 'bootstrap-rbac.json').read_text())['items']

    def of(self, kind, name=None):
        return [i for i in self.items if i['kind'] == kind and (name is None or i['metadata']['name'] == name)]

    def test_list_and_order(self):
        self.assertEqual('List', json.loads((A / 'bootstrap-rbac.json').read_text())['kind'])
        self.assertEqual('Namespace', self.items[0]['kind'])  # created before anything inside it
        self.assertEqual('ValidatingAdmissionPolicyBinding', self.items[-1]['kind'])

    def test_sa_secret_binding(self):
        self.assertEqual(1, len(self.of('ServiceAccount', 'uos-controller')))
        sec = self.of('Secret', 'uos-controller-token')[0]
        self.assertEqual('uos-system', sec['metadata']['namespace'])
        self.assertEqual('kubernetes.io/service-account-token', sec['type'])
        self.assertEqual('uos-controller', sec['metadata']['annotations']['kubernetes.io/service-account.name'])
        self.assertNotIn('data', sec)
        crb = self.of('ClusterRoleBinding', 'uos-controller')[0]
        self.assertEqual([{'kind': 'ServiceAccount', 'name': 'uos-controller', 'namespace': 'uos-system'}], crb['subjects'])

    def rules(self):
        out = {}
        for r in self.of('ClusterRole', 'uos-controller')[0]['rules']:
            for g in r['apiGroups']:
                for res in r['resources']:
                    out[(g, res)] = set(r['verbs'])
        return out

    def test_cluster_role_matches_design_3_2(self):
        r = self.rules()
        w = {'get', 'list', 'create', 'update', 'patch', 'delete'}
        self.assertEqual({'get', 'list', 'create', 'delete', 'patch'}, r[('', 'namespaces')])
        for k in [('apps', 'statefulsets'), ('', 'services'), ('', 'serviceaccounts'), ('', 'configmaps'), ('', 'persistentvolumeclaims'),
                  ('rbac.authorization.k8s.io', 'roles'), ('rbac.authorization.k8s.io', 'rolebindings'), ('networking.k8s.io', 'networkpolicies')]:
            self.assertEqual(w, r[k], k)
        self.assertEqual({'get', 'patch'}, r[('', 'persistentvolumes')])
        self.assertEqual({'get', 'list', 'delete'}, r[('', 'pods')])
        self.assertEqual({'get', 'create'}, r[('', 'pods/proxy')])
        self.assertEqual({'get', 'list'}, r[('', 'nodes')])
        self.assertEqual({'list'}, r[('', 'events')])

    def test_nothing_dangerous_is_granted(self):
        r = self.rules()
        for (g, res), verbs in r.items():
            self.assertNotIn('*', verbs)
            self.assertNotIn(res, ('secrets', 'clusterroles', 'clusterrolebindings', 'pods/exec', 'pods/attach', 'deployments', 'daemonsets'))
        self.assertNotIn('escalate', {v for vs in r.values() for v in vs})
        self.assertNotIn('bind', {v for vs in r.values() for v in vs})

    def test_deployments_are_read_only_and_only_in_uos_system(self):
        role = self.of('Role', 'uos-controller-platform')[0]
        self.assertEqual('uos-system', role['metadata']['namespace'])
        self.assertEqual([{'apiGroups': ['apps'], 'resources': ['deployments'], 'verbs': ['get', 'list']}], role['rules'])
        self.assertEqual(1, len(self.of('RoleBinding', 'uos-controller-platform')))

    def test_admission_policy_blocks_writes_outside_uos(self):
        vap = self.of('ValidatingAdmissionPolicy', 'uos-controller-scope')[0]['spec']
        self.assertEqual('Fail', vap['failurePolicy'])
        self.assertIn("system:serviceaccount:uos-system:uos-controller", vap['matchConditions'][0]['expression'])
        rule = vap['matchConstraints']['resourceRules'][0]
        self.assertEqual({'CREATE', 'UPDATE', 'DELETE'}, set(rule['operations']))
        written = {res for (g, res), v in BootstrapRbac.rules(self).items() if v & {'create', 'update', 'patch', 'delete'} and '/' not in res}
        written.discard('persistentvolumes')  # cluster scoped, has no namespace to check
        self.assertEqual(written, set(rule['resources']), 'every namespaced resource the role can write must be inside the policy')
        expr = vap['validations'][0]['expression']
        self.assertIn("startsWith('uos-')", expr)
        self.assertIn("!= 'uos-system'", expr)
        b = self.of('ValidatingAdmissionPolicyBinding')[0]['spec']
        self.assertEqual(['Deny'], b['validationActions'])
        self.assertEqual('uos-controller-scope', b['policyName'])

    def test_every_kind_is_known_to_kubepaths(self):
        known = {'Namespace', 'ServiceAccount', 'ConfigMap', 'Secret', 'Service', 'Role', 'RoleBinding', 'ClusterRole', 'ClusterRoleBinding',
                 'Deployment', 'StatefulSet', 'NetworkPolicy', 'ValidatingAdmissionPolicy', 'ValidatingAdmissionPolicyBinding'}
        self.assertLessEqual({i['kind'] for i in self.items}, known)


class Platform(unittest.TestCase):
    def test_yaml_parses_and_names_match_core(self):
        names = {d['metadata']['name'] for f in ('registry.yaml', 'updater.yaml', 'ingress.yaml') for d in load_all(f) if d['kind'] == 'Deployment'}
        self.assertEqual({'uos-registry', 'uos-updater', 'uos-ingress'}, names)  # ClusterHealth.PLATFORM_DEPLOYMENTS

    def test_ingress_deployment(self):
        dep = [d for d in load_all('ingress.yaml') if d['kind'] == 'Deployment'][0]
        self.assertEqual({'app': 'uos-ingress'}, dep['spec']['template']['metadata']['labels'])  # the NetworkPolicy selects on this
        self.assertEqual(2, dep['spec']['replicas'])
        aff = dep['spec']['template']['spec']['affinity']['podAntiAffinity']['requiredDuringSchedulingIgnoredDuringExecution'][0]
        self.assertEqual('kubernetes.io/hostname', aff['topologyKey'])
        ports = {p['containerPort'] for p in dep['spec']['template']['spec']['containers'][0]['ports']}
        self.assertEqual({443, 11443, 8080, 8880, 8881, 8882, 5671, 8444, 9543, 28082}, ports)  # KubeObjects.INGRESS_TCP_PORTS
        mounts = [m['subPath'] for m in dep['spec']['template']['spec']['containers'][0]['volumeMounts']]
        self.assertEqual(['haproxy.cfg'], mounts)  # no tenants.map any more
        svc = [d for d in load_all('ingress.yaml') if d['kind'] == 'Service'][0]
        self.assertEqual(ports, {p['port'] for p in svc['spec']['ports']})

    def test_haproxy_has_the_proven_fixes_and_no_map(self):
        cfg = (PLATFORM / 'haproxy.cfg').read_text()
        self.assertNotRegex(cfg, r'(?m)^[^#]*map\(')
        self.assertIn('timeout http-request 10s', cfg)
        self.assertIn('tcp-request content reject unless { req.ssl_hello_type 1 }', cfg)
        self.assertEqual(2, cfg.count(r'^[a-z][a-z0-9-]{1,30}[a-z0-9]\.uos\.austincloud\.com\.au$'))
        self.assertIn('hold nx 5s', cfg)

    def test_regex_agrees_with_the_plugin_name_rule(self):
        java = (pathlib.Path(__file__).resolve().parents[2] / 'src/main/java/org/apache/cloudstack/unifios/core/NameRules.java').read_text()
        self.assertIn('"^[a-z][a-z0-9-]{1,30}[a-z0-9]$"', java)

    def test_updater_configmap_placeholder_present(self):
        for f in ('updater.yaml', 'ingress.yaml'):
            self.assertIn('__CONFIG_SHA256__', (PLATFORM / f).read_text())


class ApplyScript(unittest.TestCase):
    """Runs apply-platform.sh against a stub kubectl that records its arguments. No cluster is involved."""

    def run_script(self, *args, existing=True):
        d = pathlib.Path(tempfile.mkdtemp())
        log = d / 'calls.log'
        stub = d / 'kubectl'
        stub.write_text('#!/usr/bin/env bash\n'
                        'echo "$*" >> "%s"\n'
                        'if [ "$3" = create ] && [[ "$*" == *configmap* ]]; then echo "apiVersion: v1"; echo "kind: ConfigMap"; fi\n'
                        'if [ "$3" = get ]; then %s; fi\n'
                        'if [ "$3" = apply ] || [ "$3" = replace ] || [ "$3" = create ]; then cat >/dev/null; fi\n'
                        'exit 0\n' % (log, 'exit 0' if existing else 'exit 1'))
        stub.chmod(stub.stat().st_mode | stat.S_IXUSR)
        env = dict(os.environ, KUBECTL=str(stub))
        r = subprocess.run([str(PLATFORM / 'apply-platform.sh'), *args], capture_output=True, text=True, env=env)
        calls = log.read_text().splitlines() if log.exists() else []
        shutil.rmtree(d)
        return r, calls

    def test_context_is_required(self):
        r, calls = self.run_script('--dry-run')
        self.assertEqual(2, r.returncode)
        self.assertEqual([], calls)

    def test_dry_run_never_writes(self):
        r, calls = self.run_script('--context', 'x', '--dry-run')
        self.assertEqual(0, r.returncode, r.stderr)
        writes = [c for c in calls if re.search(r' (apply|replace|create|rollout|delete|patch)( |$)', c) and 'configmap' not in c]
        self.assertTrue(writes)
        for c in writes:
            self.assertIn('--dry-run=server', c)
        self.assertFalse([c for c in calls if 'rollout' in c])
        self.assertTrue(all(c.startswith('--context x ') for c in calls))

    def test_real_run_applies_everything_and_waits(self):
        r, calls = self.run_script('--context', 'x')
        self.assertEqual(0, r.returncode, r.stderr)
        text = '\n'.join(calls)
        self.assertNotIn('--dry-run=server', text.replace('--dry-run=client', ''))
        self.assertIn('replace -f -', text)
        for d in ('uos-registry', 'uos-updater', 'uos-ingress'):
            self.assertIn('rollout status deployment/' + d, text)

    def test_configmap_created_when_absent(self):
        r, calls = self.run_script('--context', 'x', '--only', 'ingress', existing=False)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn('create -f -', '\n'.join(calls))
        self.assertNotIn('replace', '\n'.join(calls))

    def test_unknown_part_rejected(self):
        r, _ = self.run_script('--context', 'x', '--only', 'bogus')
        self.assertEqual(2, r.returncode)


if __name__ == '__main__':
    unittest.main()
