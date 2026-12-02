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
"""A minimal WebSocket client (RFC 6455) for Proxmox's vncwebsocket endpoint: binary frames, client masking, ping/pong, close.

Only what the RFB grab needs. The authorization header and the VNC ticket are secrets: they are sent, never stored or echoed in an error.
"""
import base64
import hashlib
import os
import socket
import ssl
import struct
import time
from urllib.parse import quote

GUID = b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


class WsError(Exception):
    pass


class Stream(object):
    """What the RFB layer reads and writes: exact-length reads and whole writes, with a deadline."""

    def __init__(self, deadline):
        self.deadline = deadline

    def left(self):
        remaining = self.deadline - time.time()
        if remaining <= 0:
            raise WsError("timed out")
        return remaining

    def read(self, n):
        raise NotImplementedError

    def write(self, data):
        raise NotImplementedError

    def close(self):
        pass


class TcpStream(Stream):
    def __init__(self, sock, deadline):
        Stream.__init__(self, deadline)
        self.sock = sock

    def read(self, n):
        buf = bytearray()
        while len(buf) < n:
            self.sock.settimeout(self.left())
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise WsError("the connection closed")
            buf += chunk
        return bytes(buf)

    def write(self, data):
        self.sock.settimeout(self.left())
        self.sock.sendall(data)

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass


class WebSocketStream(TcpStream):
    """Binary messages are concatenated into one byte stream, which is what RFB expects."""

    def __init__(self, sock, deadline):
        TcpStream.__init__(self, sock, deadline)
        self._buf = bytearray()

    def write(self, data):
        mask = os.urandom(4)
        n = len(data)
        head = bytearray([0x82])
        if n < 126:
            head.append(0x80 | n)
        elif n < 65536:
            head.append(0x80 | 126)
            head += struct.pack(">H", n)
        else:
            head.append(0x80 | 127)
            head += struct.pack(">Q", n)
        TcpStream.write(self, bytes(head) + mask + _mask_big(data, mask))

    def _frame(self):
        b1, b2 = struct.unpack(">BB", TcpStream.read(self, 2))
        opcode = b1 & 0x0F
        length = b2 & 0x7F
        if length == 126:
            length = struct.unpack(">H", TcpStream.read(self, 2))[0]
        elif length == 127:
            length = struct.unpack(">Q", TcpStream.read(self, 8))[0]
        if length > 64 * 1024 * 1024:
            raise WsError("a frame is too large")
        mask = TcpStream.read(self, 4) if b2 & 0x80 else None
        payload = TcpStream.read(self, length) if length else b""
        if mask:
            payload = _mask_big(payload, mask)
        return opcode, payload

    def read(self, n):
        while len(self._buf) < n:
            opcode, payload = self._frame()
            if opcode in (0x0, 0x2):
                self._buf += payload
            elif opcode == 0x9:
                self._control(0xA, payload)
            elif opcode == 0x8:
                raise WsError("the server closed the connection")
        out = bytes(self._buf[:n])
        del self._buf[:n]
        return out

    def _control(self, opcode, payload):
        mask = os.urandom(4)
        try:
            TcpStream.write(self, bytes([0x80 | opcode, 0x80 | len(payload)]) + mask + _mask_big(payload, mask))
        except OSError:
            pass  # a pong the peer no longer wants (it has finished and closed) is not an error


def _mask_big(data, mask):
    if not data:
        return b""
    full = (mask * (len(data) // 4 + 1))[:len(data)]
    return (int.from_bytes(data, "big") ^ int.from_bytes(full, "big")).to_bytes(len(data), "big")


def _connect(host, port, validate_tls, deadline, use_tls=True):
    sock = socket.create_connection((host, port), timeout=max(1.0, min(10.0, deadline - time.time())))
    if not use_tls:
        return sock
    ctx = ssl.create_default_context()
    if not validate_tls:
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
    return ctx.wrap_socket(sock, server_hostname=host)


def open_vnc_websocket(host, api_port, node, vmid, vnc_port, ticket, authorization, validate_tls, deadline, use_tls=True):
    """Upgrade to /api2/json/nodes/<node>/qemu/<vmid>/vncwebsocket and return a stream that carries the RFB conversation."""
    sock = _connect(host, api_port, validate_tls, deadline, use_tls)
    key = base64.b64encode(os.urandom(16)).decode("ascii")
    path = "/api2/json/nodes/%s/qemu/%s/vncwebsocket?port=%d&vncticket=%s" % (quote(str(node), safe=""), quote(str(vmid), safe=""), int(vnc_port), quote(ticket, safe=""))
    request = ("GET %s HTTP/1.1\r\nHost: %s:%d\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: %s\r\n"
               "Sec-WebSocket-Version: 13\r\nSec-WebSocket-Protocol: binary\r\nAuthorization: %s\r\n\r\n") % (path, host, api_port, key, authorization)
    stream = WebSocketStream(sock, deadline)
    TcpStream.write(stream, request.encode("latin-1"))
    head = b""
    while b"\r\n\r\n" not in head:
        sock.settimeout(stream.left())
        chunk = sock.recv(1)
        if not chunk:
            raise WsError("the connection closed during the upgrade")
        head += chunk
        if len(head) > 16384:
            raise WsError("the upgrade reply is too large")
    status = head.split(b"\r\n", 1)[0].decode("latin-1")
    if " 101 " not in status:
        raise WsError("the Proxmox websocket upgrade was refused (" + status[:60] + ")")
    accept = base64.b64encode(hashlib.sha1(key.encode("ascii") + GUID).digest()).decode("ascii")
    if ("sec-websocket-accept: " + accept).lower() not in head.decode("latin-1").lower():
        raise WsError("the websocket accept key does not match")
    return stream


def open_vnc_tcp(host, vnc_port, deadline):
    """A plain RFB socket, for a Proxmox node whose VNC port is reachable directly (the design's Q8 alternative)."""
    return TcpStream(socket.create_connection((host, int(vnc_port)), timeout=max(1.0, min(10.0, deadline - time.time()))), deadline)
