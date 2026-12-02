#!/usr/bin/env python3
"""Routing test for platform/haproxy.cfg (DESIGN 3.7, P1) with a fake kube-dns.

Runs on the Docker host named by DOCKER_CONTEXT (default hermes-remote): a throwaway bridge network, a "backend"
container (fake DNS on udp 5353 plus fake console listeners) and the real haproxy:3.2 image with the production
config, changed in one line only: `parse-resolv-conf` becomes `nameserver fake <backend>:5353`.
The checks run from a third container on the same network. Nothing touches a Kubernetes cluster.
"""
import os, pathlib, subprocess, sys, tempfile, time

CTX = os.environ.get('DOCKER_CONTEXT', 'hermes-remote')
HERE = pathlib.Path(__file__).resolve().parent
CFG = HERE.parent.parent / 'src/main/resources/org/apache/cloudstack/unifios/assets/platform/haproxy.cfg'
NET = 'uos-rt-net'
IMG_PY = 'python:3.12-alpine'

BACKEND = r"""
import socket, socketserver, threading, struct, time
import sys
MY_IP = sys.argv[1]
PUBLISHED = {'acme', 'bravo'}
QUERIES = []
HTTP_PORTS = [8080, 8880, 8881, 8882]
TLS_PORTS = [443, 5671, 8444, 9543, 28082]

def dns():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind(('0.0.0.0', 5353))
    while True:
        data, addr = s.recvfrom(512)
        i, labels = 12, []
        while data[i]:
            labels.append(data[i + 1:i + 1 + data[i]].decode()); i += data[i] + 1
        qtype = struct.unpack('!H', data[i + 1:i + 3])[0]
        name = '.'.join(labels).lower(); QUERIES.append(name)
        question = data[12:i + 5]
        ok = name.startswith('uos-0.uos.uos-') and name.endswith('.svc.cluster.local') and name.split('.')[2][4:] in PUBLISHED
        if ok and qtype == 1:
            resp = data[:2] + b'\x81\x80\x00\x01\x00\x01\x00\x00\x00\x00' + question + b'\xc0\x0c\x00\x01\x00\x01\x00\x00\x00\x05\x00\x04' + socket.inet_aton(MY_IP)
        else:
            rcode = 0 if ok else 3
            resp = data[:2] + bytes([0x81, 0x80 | rcode]) + b'\x00\x01\x00\x00\x00\x00\x00\x00' + question
        s.sendto(resp, addr)

class H(socketserver.BaseRequestHandler):
    def handle(self):
        port = self.server.server_address[1]
        if port in HTTP_PORTS:
            req = self.request.recv(4096).decode('latin1')
            host = [l.split(':', 1)[1].strip() for l in req.split('\r\n') if l.lower().startswith('host:')]
            body = 'backend-http port=%d host=%s' % (port, host[0] if host else '')
            self.request.sendall(('HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n%s' % (len(body), body)).encode())
        else:
            self.request.recv(4096)
            self.request.sendall(b'backend-tls port=%d' % port)

class C(socketserver.BaseRequestHandler):  # control: "publish <label>", "queries"
    def handle(self):
        cmd = self.request.recv(200).decode().split()
        if cmd[0] == 'publish': PUBLISHED.add(cmd[1]); self.request.sendall(b'ok')
        else: self.request.sendall('\n'.join(QUERIES).encode())

class S(socketserver.ThreadingTCPServer):
    allow_reuse_address = True; daemon_threads = True

threading.Thread(target=dns, daemon=True).start()
for p in HTTP_PORTS + TLS_PORTS:
    threading.Thread(target=S(('0.0.0.0', p), H).serve_forever, daemon=True).start()
threading.Thread(target=S(('0.0.0.0', 9999), C).serve_forever, daemon=True).start()
print('ready', flush=True)
time.sleep(3600)
"""

CLIENT = r"""
import socket, ssl, sys, time
PROXY, BACKEND = sys.argv[1], sys.argv[2]
DOM = '.uos.austincloud.com.au'
results = []
def check(name, ok, detail=''):
    results.append(ok); print(('PASS ' if ok else 'FAIL ') + name + (' -- ' + detail if detail else ''), flush=True)

def http(host, port=8080, raw=None):
    s = socket.create_connection((PROXY, port), timeout=8)
    s.sendall((raw or 'GET / HTTP/1.1\r\nHost: %s\r\nConnection: close\r\n\r\n' % host).encode())
    out = b''
    try:
        while True:
            d = s.recv(4096)
            if not d: break
            out += d
    except OSError: pass
    s.close(); return out.decode('latin1')

def hello(sni):
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT); ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
    i, o = ssl.MemoryBIO(), ssl.MemoryBIO()
    obj = ctx.wrap_bio(i, o, server_hostname=sni)
    try: obj.do_handshake()
    except ssl.SSLWantReadError: pass
    return o.read()

def tls(sni, port=443, payload=None):
    s = socket.create_connection((PROXY, port), timeout=8)
    try:
        s.sendall(payload if payload is not None else hello(sni))
        out = b''
        while True:
            d = s.recv(4096)
            if not d: break
            out += d
        return out.decode('latin1')
    except OSError: return ''
    finally: s.close()

def control(msg):
    s = socket.create_connection((BACKEND, 9999), timeout=5); s.sendall(msg.encode()); s.shutdown(socket.SHUT_WR)
    out = b''
    while True:
        d = s.recv(4096)
        if not d: break
        out += d
    return out.decode()

r = http('acme' + DOM); check('http known host routes to backend', '200 OK' in r and 'host=acme' + DOM in r, r[:60])
r = http('ACME' + DOM + ':8080'); check('http host is case-insensitive and may carry a port', '200 OK' in r)
for p in (8880, 8881, 8882):
    check('http port %d keeps its port to the backend' % p, 'port=%d' % p in http('acme' + DOM, p))
check('http unknown tenant -> 404', ' 404 ' in http('ghost' + DOM).split('\r\n')[0])
check('http foreign host -> 404', ' 404 ' in http('evil.example.com').split('\r\n')[0])
check('http dotted label -> 404', ' 404 ' in http('x.acme' + DOM).split('\r\n')[0])
check('http no Host header -> 404', ' 404 ' in http('', raw='GET / HTTP/1.0\r\n\r\n').split('\r\n')[0])

r = tls('acme' + DOM); check('tls 443 known sni routes', r == 'backend-tls port=443', r)
r = tls('acme' + DOM, 11443); check('tls 11443 is sent to backend 443', r == 'backend-tls port=443', r)
r = tls('bravo' + DOM, 5671); check('tls 5671 keeps its port', r == 'backend-tls port=5671', r)
r = tls('ghost' + DOM); check('tls unknown tenant is dropped', r == '', r)
r = tls('evil.example.com'); check('tls foreign sni is dropped', r == '', r)
ctx_nosni = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT); ctx_nosni.check_hostname = False; ctx_nosni.verify_mode = ssl.CERT_NONE
i, o = ssl.MemoryBIO(), ssl.MemoryBIO(); ob = ctx_nosni.wrap_bio(i, o)
try: ob.do_handshake()
except ssl.SSLWantReadError: pass
r = tls('', payload=o.read()); check('tls without sni is dropped', r == '', r)
r = tls('', payload=b'GET / HTTP/1.0\r\n\r\n'); check('non-TLS bytes on a TLS port are dropped (no loop back)', r == '', r)

q = control('queries')
check('hostile names never reach DNS', 'example.com' not in q and 'x.acme' not in q and q.count('\n') >= 1, q.replace('\n', ' | ')[:200])

# publish gate: an unpublished tenant is refused, and reachable within a few seconds of its DNS record appearing
check('before publish: late tenant is 404', ' 404 ' in http('late' + DOM).split('\r\n')[0])
control('publish late'); t0 = time.time(); ok = False
while time.time() - t0 < 15:
    if '200 OK' in http('late' + DOM): ok = True; break
    time.sleep(1)
check('after publish: late tenant reachable without any reload (%.0fs)' % (time.time() - t0), ok and time.time() - t0 < 10)

# timeout http-request 10s: a client that never finishes its headers is cut off
t0 = time.time(); s = socket.create_connection((PROXY, 8080), timeout=20); s.sendall(b'GET / HTTP/1.1\r\nHost: acme')
try:
    while s.recv(100): pass
except OSError: pass
dt = time.time() - t0; s.close()
check('slow header client is cut off near 10s (%.1fs)' % dt, 8 <= dt <= 13)
sys.exit(0 if all(results) else 1)
"""

def d(*a, **kw):
    return subprocess.run(['docker', '--context', CTX, *a], capture_output=True, text=True, **kw)

def must(*a, **kw):
    r = d(*a, **kw)
    if r.returncode:
        sys.exit('docker %s failed: %s' % (' '.join(a[:3]), r.stderr.strip()))
    return r.stdout

def cleanup():
    for c in ('uos-rt-backend', 'uos-rt-haproxy'):
        d('rm', '-f', c)
    d('network', 'rm', NET)

def ip_of(c):
    return must('inspect', '-f', '{{(index .NetworkSettings.Networks "%s").IPAddress}}' % NET, c).strip()

def main():
    cleanup()
    cfg0 = CFG.read_text()
    assert cfg0.count('parse-resolv-conf') == 1
    tmp = pathlib.Path(tempfile.mkdtemp())
    (tmp / 'backend.py').write_text(BACKEND); (tmp / 'client.py').write_text(CLIENT)
    try:
        must('network', 'create', NET)
        must('create', '--name', 'uos-rt-backend', '--network', NET, IMG_PY, 'sh', '-c', 'python -u /backend.py $(hostname -i)')
        must('cp', str(tmp / 'backend.py'), 'uos-rt-backend:/backend.py'); must('start', 'uos-rt-backend')
        backend_ip = ip_of('uos-rt-backend')
        (tmp / 'h.cfg').write_text(cfg0.replace('parse-resolv-conf', 'nameserver fake %s:5353' % backend_ip))
        must('create', '--name', 'uos-rt-haproxy', '--network', NET, '--user', '0', 'haproxy:3.2', 'haproxy', '-f', '/h.cfg')
        must('cp', str(tmp / 'h.cfg'), 'uos-rt-haproxy:/h.cfg'); must('start', 'uos-rt-haproxy')
        proxy_ip = ip_of('uos-rt-haproxy')
        time.sleep(3)
        r = subprocess.run(['docker', '--context', CTX, 'run', '--rm', '-i', '--network', NET, IMG_PY, 'python', '-u', '-', proxy_ip, backend_ip],
                           input=CLIENT, text=True)
        print('--- haproxy log (tail) ---'); l = d('logs', '--tail', '12', 'uos-rt-haproxy'); print(l.stdout, l.stderr)
        return r.returncode
    finally:
        cleanup()

if __name__ == '__main__':
    sys.exit(main())
