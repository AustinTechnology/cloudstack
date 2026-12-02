# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information
# regarding copyright ownership.  The ASF licenses this file
# to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#   http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.
"""Scripted stand-ins: an RFB server (over a plain socket or a WebSocket) and a System that pretends to be qemu-nbd, mount and rbd."""
import base64
import hashlib
import os
import socket
import struct
import threading

from rlw import des
from rlw.system import CommandFailed
from rlw.ws import GUID


def _recv(sock, n):
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise EOFError
        buf += chunk
    return buf


def _linger(conn):
    """Half-close and read until the client closes: closing with unread data (a pong) would reset the connection and lose the client's last bytes."""
    conn.shutdown(socket.SHUT_WR)
    conn.settimeout(3)
    try:
        while conn.recv(4096):
            pass
    except OSError:
        pass


class RfbServer(object):
    """One RFB conversation on a socket: RFB 3.8 with VNC auth by default, a 16x8 screen delivered as two Raw rectangles."""

    def __init__(self, password="ticket12", version=b"RFB 003.008\n", width=16, height=8, fill=None, wrong_encoding=False, send_bell=True):
        self.password, self.version, self.width, self.height = password, version, width, height
        self.fill = fill
        self.wrong_encoding = wrong_encoding
        self.send_bell = send_bell
        self.auth_ok = None
        self.client_requests = []

    def pixel(self, x, y):
        if self.fill is not None:
            return self.fill
        return bytes([(x * 16) % 256, (y * 32) % 256, (x + y) % 256, 0])  # B G R x

    def serve(self, io):
        """io has recv(n) and send(bytes)."""
        io.send(self.version)
        minor = int(self.version[8:11])
        client_version = io.recv(12)
        self.client_requests.append(client_version)
        challenge = bytes(range(100, 116))
        if minor >= 7:
            io.send(bytes([1, 2]))
            chosen = io.recv(1)[0]
        else:
            io.send(struct.pack(">I", 2))
            chosen = 2
        if chosen == 2:
            io.send(challenge)
            answer = io.recv(16)
            self.auth_ok = answer == des.vnc_response(self.password, challenge)
            io.send(struct.pack(">I", 0 if self.auth_ok else 1))
            if not self.auth_ok:
                return
        elif minor >= 7:
            io.send(struct.pack(">I", 0))
        io.recv(1)  # ClientInit
        name = b"qemu"
        io.send(struct.pack(">HH", self.width, self.height) + bytes(16) + struct.pack(">I", len(name)) + name)
        io.recv(20)  # SetPixelFormat
        io.recv(8)  # SetEncodings (one encoding)
        io.recv(10)  # FramebufferUpdateRequest
        if self.send_bell:
            io.send(b"\x02")
        half = self.height // 2
        for y0, h in ((0, half), (half, self.height - half)):
            rect = b"".join(self.pixel(x, y) for y in range(y0, y0 + h) for x in range(self.width))
            enc = 5 if self.wrong_encoding else 0
            io.send(b"\x00\x00" + struct.pack(">H", 1) + struct.pack(">HHHHi", 0, y0, self.width, h, enc) + rect)


class SockIo(object):
    def __init__(self, sock):
        self.sock = sock

    def recv(self, n):
        return _recv(self.sock, n)

    def send(self, data):
        self.sock.sendall(data)


def serve_tcp(server):
    """Starts a listener; returns (port, thread)."""
    ls = socket.socket()
    ls.bind(("127.0.0.1", 0))
    ls.listen(1)

    def run():
        conn, _ = ls.accept()
        try:
            server.serve(SockIo(conn))
            _linger(conn)
        except (EOFError, OSError):
            pass
        finally:
            conn.close()
            ls.close()
    t = threading.Thread(target=run, daemon=True)
    t.start()
    return ls.getsockname()[1], t


class WsIo(object):
    """Server side of a WebSocket: reads masked client frames into a byte stream, sends unmasked binary frames (split into two to test reassembly)."""

    def __init__(self, sock):
        self.sock = sock
        self.buf = b""

    def recv(self, n):
        while len(self.buf) < n:
            b1, b2 = _recv(self.sock, 2)
            length = b2 & 0x7F
            if length == 126:
                length = struct.unpack(">H", _recv(self.sock, 2))[0]
            elif length == 127:
                length = struct.unpack(">Q", _recv(self.sock, 8))[0]
            mask = _recv(self.sock, 4)
            data = bytearray(_recv(self.sock, length))
            assert b2 & 0x80, "the client must mask its frames"
            for i in range(len(data)):
                data[i] ^= mask[i % 4]
            if b1 & 0x0F in (0, 2):
                self.buf += bytes(data)
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def send(self, data):
        # a ping in front of every message: the client must answer it and carry on
        self.sock.sendall(b"\x89\x00")
        cut = max(1, len(data) // 2)
        for first, part in ((True, data[:cut]), (False, data[cut:])):
            if not part:
                continue
            op = 0x02 if first else 0x00
            fin = 0x80 if not first or len(part) == len(data) else 0x00
            head = bytes([fin | op])
            n = len(part)
            head += bytes([n]) if n < 126 else (bytes([126]) + struct.pack(">H", n) if n < 65536 else bytes([127]) + struct.pack(">Q", n))
            self.sock.sendall(head + part)


def serve_ws(server, expect):
    ls = socket.socket()
    ls.bind(("127.0.0.1", 0))
    ls.listen(1)

    def run():
        conn, _ = ls.accept()
        try:
            head = b""
            while b"\r\n\r\n" not in head:
                head += conn.recv(1)
            text = head.decode("latin-1")
            expect["request"] = text
            key = [l.split(": ", 1)[1] for l in text.split("\r\n") if l.lower().startswith("sec-websocket-key")][0]
            accept = base64.b64encode(hashlib.sha1(key.encode() + GUID).digest()).decode()
            conn.sendall(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: %s\r\n\r\n" % accept).encode())
            server.serve(WsIo(conn))
            _linger(conn)
        except (EOFError, OSError, AssertionError) as e:
            expect["error"] = repr(e)
        finally:
            conn.close()
            ls.close()
    t = threading.Thread(target=run, daemon=True)
    t.start()
    return ls.getsockname()[1], t


class FakeSystem(object):
    """qemu-nbd, mount, umount and rbd as a state machine. `volumes` maps a partition path to {guest path: bytes or ("symlink", target)}."""

    def __init__(self, tmp, cfg, parts=None, volumes=None):
        self.tmp, self.cfg = tmp, cfg
        self.parts = parts or {}
        self.volumes = volumes or {}
        self.commands = []
        self.nbd = set()
        self.mounts = {}
        self.images = set()
        self.snaps = set()
        self.parents = {}
        self.fail_connect = False
        self.fail_umount = False
        self.unmountable = set()

    # System interface
    def run(self, argv, timeout=120, check=True, privileged=True):
        self.commands.append(list(argv))
        cmd = argv[0]
        if cmd == "qemu-nbd":
            if "--disconnect" in argv:
                self.nbd.discard(argv[-1])
                return 0, "", ""
            if self.fail_connect:
                raise CommandFailed(argv, 1, "Could not open backing file: NFS unreachable")
            self.nbd.add(argv[argv.index("--connect") + 1])
            return 0, "", ""
        if cmd == "mount":
            dev, mnt = argv[-2], argv[-1]
            if dev in self.unmountable or argv[argv.index("-t") + 1] in self.unmountable:
                raise CommandFailed(argv, 32, "wrong fs type")
            self.mounts[mnt] = dev
            for path, content in self.volumes.get(dev, {}).items():
                full = os.path.join(mnt, path.strip("/").replace("\\", "/"))
                os.makedirs(os.path.dirname(full), exist_ok=True)
                if isinstance(content, tuple):
                    os.symlink(content[1], full)
                else:
                    with open(full, "wb") as f:
                        f.write(content)
            return 0, "", ""
        if cmd == "umount":
            if not self.fail_umount:
                self.mounts.pop(argv[-1], None)
            return 0, "", ""
        return 0, "", ""

    def rbd(self, args, check=True):
        self.commands.append(["rbd"] + list(args))
        a = list(args)
        if a[0] == "snap" and a[1] == "create":
            self.snaps.add(a[2])
        elif a[0] == "clone":
            self.images.add(a[-1])
            self.parents[a[-1]] = a[-2]
        elif a[0] == "rm":
            self.images.discard(a[1])
        elif a[0] == "snap" and a[1] == "rm":
            self.snaps.discard(a[2])
        return 0, "", ""

    def sleep(self, seconds):
        pass

    def pick_nbd(self):
        return "/dev/nbd0"

    def release_nbd_lock(self):
        pass

    def is_connected(self, dev):
        return dev in self.nbd

    def partitions(self, dev):
        return self.parts.get(dev, [])

    def is_mounted(self, mnt):
        return mnt in self.mounts

    def rbd_exists(self, spec):
        return spec in self.images

    def rbd_snap_exists(self, image, snap):
        return image + "@" + snap in self.snaps

    def rbd_parent(self, spec):
        p = self.parents.get(spec)
        return tuple(p.split("@", 1)) if p else None
