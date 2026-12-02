#!/usr/bin/env python3
"""uos-updater: turns UniFi OS update requests into StatefulSet image changes.

Watches StatefulSets labelled uos.austincloud.com.au/managed=true.
  annotation uos.austincloud.com.au/update-sha256  <- written by the tenant's uos-supervisor sidecar when the
                                                       console asks its supervisor to apply a downloaded installer
  annotation uos.austincloud.com.au/version        <- desired UniFi OS Server version (plugin at create, or this updater
                                                       on a console request)
For the desired version it makes sure uosserver:<version> is in the cluster registry (download the official
installer, check its sha256 against Ubiquiti's firmware API, unzip image.tar, push the OCI blobs), then points the
StatefulSet's containers at it and sets APP_VERSION. Kubernetes then recreates the pod on the same volumes, which is
what the vendor installer does to the podman container.

Progress is reported in the annotation uos.austincloud.com.au/update-status as JSON (DESIGN 5.1):
  {"phase": "requested|importing|rolled|rejected|failed", "version": "5.1.43", "from": "5.1.42",
   "source": "console|admin", "at": "<UTC>", "detail": "..."}
A requested version lower than the running one is rejected. The updater never touches replicas or template annotations.
"""
import hashlib, json, os, re, ssl, sys, tarfile, tempfile, time, urllib.error, urllib.request, zipfile

PREFIX = 'uos.austincloud.com.au/'
REG_PUSH = os.environ.get('REGISTRY_PUSH', 'http://uos-registry.uos-system.svc:5000')
REG_PULL = os.environ.get('REGISTRY_PULL', 'localhost:30500')
REPO = 'uosserver'
FW_API = ('https://fw-update.ubnt.com/api/firmware?filter=eq~~product~~unifi-os-server'
          '&filter=eq~~platform~~linux-x64&sort=-version&limit=200')
UA = {'User-Agent': 'curl/8.5.0'}
SA = '/var/run/secrets/kubernetes.io/serviceaccount'
API = 'https://kubernetes.default.svc'
INTERVAL = int(os.environ.get('INTERVAL', '20'))
OCI_MANIFEST = 'application/vnd.docker.distribution.manifest.v2+json'


def log(*a):
    print(time.strftime('%Y-%m-%dT%H:%M:%S'), *a, flush=True)


def k8s(method, path, body=None, ctype='application/json'):
    tok = open(f'{SA}/token').read().strip()
    ctx = ssl.create_default_context(cafile=f'{SA}/ca.crt')
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, method=method,
                                 headers={'Authorization': f'Bearer {tok}', 'Content-Type': ctype})
    with urllib.request.urlopen(req, context=ctx, timeout=30) as r:
        return json.loads(r.read() or b'{}')


def releases():
    with urllib.request.urlopen(urllib.request.Request(FW_API, headers=UA), timeout=30) as r:
        fw = json.load(r).get('_embedded', {}).get('firmware', [])
    return [{'version': f['version'].lstrip('v'), 'sha256': f.get('sha256_checksum'), 'channel': f.get('channel'),
             'url': f['_links']['data']['href']} for f in fw]


def reg(method, path, data=None, headers=None):
    req = urllib.request.Request(REG_PUSH + path, data=data, method=method, headers=headers or {})
    return urllib.request.urlopen(req, timeout=600)


def reg_has(path):
    try:
        reg('HEAD', path, headers={'Accept': OCI_MANIFEST})
        return True
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return False
        raise


def push_blob(digest, size, fileobj):
    if reg_has(f'/v2/{REPO}/blobs/{digest}'):
        return 'exists'
    loc = reg('POST', f'/v2/{REPO}/blobs/uploads/').headers['Location']
    sep = '&' if '?' in loc else '?'
    url = loc if loc.startswith('http') else REG_PUSH + loc
    req = urllib.request.Request(f'{url}{sep}digest={digest}', data=fileobj, method='PUT',
                                 headers={'Content-Type': 'application/octet-stream', 'Content-Length': str(size)})
    urllib.request.urlopen(req, timeout=1800)
    return 'pushed'


def image_present(tag):
    return reg_has(f'/v2/{REPO}/manifests/{tag}')


def ensure_image(rel):
    """Import the release into the registry unless the tag exists. Tags are never re-pushed."""
    tag = rel['version']
    if image_present(tag):
        return
    log(f'image {tag} not in registry: downloading installer')
    with tempfile.TemporaryDirectory(dir=os.environ.get('WORKDIR', '/work')) as d:
        inst = os.path.join(d, 'installer')
        h = hashlib.sha256()
        with urllib.request.urlopen(urllib.request.Request(rel['url'], headers=UA), timeout=1800) as r, open(inst, 'wb') as f:
            while chunk := r.read(1 << 20):
                h.update(chunk); f.write(chunk)
        if rel['sha256'] and h.hexdigest() != rel['sha256']:
            raise RuntimeError(f'installer sha256 mismatch for {tag}')
        log(f'installer {tag} verified ({h.hexdigest()[:12]}…); pushing image')
        small, manifest_digest = {}, None
        with zipfile.ZipFile(inst) as z, z.open('image.tar') as it, tarfile.open(fileobj=it, mode='r|') as t:
            for m in t:
                if not m.isfile():
                    continue
                if m.name.startswith('blobs/sha256/'):
                    dg = 'sha256:' + m.name.rsplit('/', 1)[1]
                    f = t.extractfile(m)
                    if m.size < 1 << 20:
                        small[dg] = f.read()
                        res = push_blob(dg, m.size, small[dg])
                    else:
                        res = push_blob(dg, m.size, f)
                    log(f'  blob {dg[:19]} {m.size} {res}')
                elif m.name == 'index.json':
                    idx = json.loads(t.extractfile(m).read())
                    manifest_digest = idx['manifests'][0]['digest']
        body = small[manifest_digest]
        mt = json.loads(body).get('mediaType', OCI_MANIFEST)
        reg('PUT', f'/v2/{REPO}/manifests/{tag}', data=body, headers={'Content-Type': mt})
        log(f'image {REG_PULL}/{REPO}:{tag} ready')


def patch_sts(ns, name, body, strategic=False):
    ct = 'application/strategic-merge-patch+json' if strategic else 'application/merge-patch+json'
    return k8s('PATCH', f'/apis/apps/v1/namespaces/{ns}/statefulsets/{name}', body, ct)


def version_key(v):
    """'5.1.43' -> (5, 1, 43); None when it is not a plain dotted number."""
    m = re.fullmatch(r'v?(\d+(?:\.\d+)*)', (v or '').strip())
    return tuple(int(x) for x in m.group(1).split('.')) if m else None


def running_version(spec):
    """The version the 'uos' container runs, from its image tag."""
    for c in spec['containers']:
        if c['name'] == 'uos':
            return c['image'].rsplit(':', 1)[1] if ':' in c['image'].rsplit('/', 1)[-1] else None
    return None


def utcnow():
    return time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())


def status_json(phase, version, frm, source, detail=''):
    return json.dumps({'phase': phase, 'version': version, 'from': frm, 'source': source, 'at': utcnow(), 'detail': detail},
                      separators=(',', ':'))


def same_status(old, new):
    """True when the live annotation already says the same thing (ignoring the timestamp), so no rewrite is needed."""
    try:
        a, b = json.loads(old), json.loads(new)
    except (TypeError, ValueError):
        return False
    return all(a.get(k) == b.get(k) for k in ('phase', 'version', 'from', 'source', 'detail'))


def set_status(sts, phase, version, frm, source, detail='', extra=None):
    """Write update-status (plus any extra annotation changes) unless it is unchanged. Returns True when written."""
    md = sts['metadata']; ann = md.setdefault('annotations', {})
    new = status_json(phase, version, frm, source, detail)
    if not extra and same_status(ann.get(PREFIX + 'update-status'), new):
        return False
    patch_sts(md['namespace'], md['name'], {'metadata': {'annotations': {PREFIX + 'update-status': new, **(extra or {})}}})
    ann[PREFIX + 'update-status'] = new
    for k, v in (extra or {}).items():
        if v is None:
            ann.pop(k, None)
        else:
            ann[k] = v
    return True


FAIL_RETRY = int(os.environ.get('FAIL_RETRY', '300'))
_failed = {}  # (namespace/name, version) -> time of the last failed import, so a bad download is not retried every cycle


def reconcile(sts, rels):
    md = sts['metadata']; ns, name = md['namespace'], md['name']; ann = md.setdefault('annotations', {})
    spec = sts['spec']['template']['spec']
    running = running_version(spec)
    source = 'admin'
    req = ann.get(PREFIX + 'update-sha256')
    if req:
        # The in-app Update button. Only a release Ubiquiti publishes is accepted (matched by installer sha256).
        rel = next((r for r in rels if r['sha256'] == req), None)
        clear = {PREFIX + 'update-sha256': None, PREFIX + 'update-requested-at': None}
        if not rel:
            log(f'{ns}/{name}: requested installer {req[:12]} is not a published release; rejecting')
            set_status(sts, 'rejected', None, running, 'console', f'unknown installer {req[:12]}', extra=clear)
            return
        old, new = version_key(running), version_key(rel['version'])
        if old and new and new < old:
            log(f'{ns}/{name}: console requested {rel["version"]}, lower than running {running}; rejecting')
            set_status(sts, 'rejected', rel['version'], running, 'console',
                       f'version {rel["version"]} is lower than the running {running}', extra=clear)
            return
        log(f'{ns}/{name}: console requested update to {rel["version"]}')
        set_status(sts, 'requested', rel['version'], running, 'console', '',
                   extra={**clear, PREFIX + 'version': rel['version']})
        ann[PREFIX + 'version'] = rel['version']
    want = (ann.get(PREFIX + 'version') or '').lstrip('v')
    if not want:
        return
    try:
        st = json.loads(ann.get(PREFIX + 'update-status') or '')
    except ValueError:
        st = {}
    if st.get('version') == want and st.get('source') == 'console':
        source = 'console'
    image = f'{REG_PULL}/{REPO}:{want}'
    initc = spec.get('initContainers', [])
    current = all(c['image'] == image for c in spec['containers'] + initc)
    old, new = version_key(running), version_key(want)
    if not current and old and new and new < old:
        set_status(sts, 'rejected', want, running, source, f'version {want} is lower than the running {running}')
        return
    rel = next((r for r in rels if r['version'] == want), None)
    if not rel:
        if not current:
            log(f'{ns}/{name}: version {want} not found in the firmware API')
            set_status(sts, 'failed', want, running, source, f'version {want} is not a published release')
        return
    key = (f'{ns}/{name}', want)
    if time.time() - _failed.get(key, 0) < FAIL_RETRY:
        return
    if not image_present(want):  # cheap HEAD; also covers a freshly created StatefulSet whose tag is not imported yet
        set_status(sts, 'importing', want, running, source, 'downloading and verifying the installer')
        try:
            ensure_image(rel)
        except Exception as e:
            _failed[key] = time.time()
            log(f'{ns}/{name}: import of {want} failed: {e}')
            set_status(sts, 'failed', want, running, source, f'image import failed: {str(e)[:200]}')
            return
        _failed.pop(key, None)
    if current:
        return
    upd = lambda cs: [{'name': c['name'], 'image': image,
                       **({'env': [{'name': 'APP_VERSION', 'value': want}]} if c['name'] == 'uos' else {})} for c in cs]
    patch_sts(ns, name, {'spec': {'template': {'spec': {'containers': upd(spec['containers']),
                                                          'initContainers': upd(initc)}}}}, strategic=True)
    set_status(sts, 'rolled', want, running, source, '')
    log(f'{ns}/{name}: StatefulSet now on {image}')


def main():
    log('uos-updater starting; registry push', REG_PUSH, 'pull', REG_PULL)
    rels, rels_at = [], 0
    while True:
        try:
            if time.time() - rels_at > 600:
                rels, rels_at = releases(), time.time()
            items = k8s('GET', '/apis/apps/v1/statefulsets?labelSelector=' + PREFIX + 'managed%3Dtrue')['items']
            for s in items:
                try:
                    reconcile(s, rels)
                except Exception as e:
                    log(f'{s["metadata"]["namespace"]}/{s["metadata"]["name"]}: error {e}')
        except Exception as e:
            log('loop error', e)
        time.sleep(INTERVAL)


if __name__ == '__main__':
    main()
