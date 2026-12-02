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
import os
import sys
import time
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from rlw import png, rfb, ws  # noqa: E402
from rlw.ops import screenshot  # noqa: E402
from tests.fakes import RfbServer, serve_tcp, serve_ws  # noqa: E402


def expected_rgb(server):
    out = b""
    for y in range(server.height):
        for x in range(server.width):
            b, g, r, _ = server.pixel(x, y)
            out += bytes([r, g, b])
    return out


class RfbOverTcpTest(unittest.TestCase):
    def grab(self, server, password="ticket12"):
        port, t = serve_tcp(server)
        stream = ws.open_vnc_tcp("127.0.0.1", port, time.time() + 10)
        try:
            return rfb.screenshot(stream, password)
        finally:
            stream.close()
            t.join(2)

    def test_full_frame_comes_back_as_a_png_with_the_right_pixels(self):
        server = RfbServer()
        shot = self.grab(server)
        self.assertTrue(server.auth_ok)
        w, h, rgb = png.decode_rgb(shot["png"])
        self.assertEqual((w, h), (16, 8))
        self.assertEqual(rgb, expected_rgb(server))
        self.assertFalse(shot["blank"])

    def test_a_text_console_is_not_blank_but_a_lone_cursor_is(self):
        import struct as st
        from rlw.rfb import is_blank
        black, grey = 0, 0x00a8a8a8
        text = [black] * (720 * 400 - 1131) + [grey] * 1131      # the L1 login prompt: two colours, 1131 grey pixels
        cursor = [black] * (720 * 400 - 144) + [grey] * 144      # a 9x16 block cursor on a black screen
        pack = lambda px: bytearray(st.pack("<%dI" % len(px), *px))
        self.assertFalse(is_blank(pack(text)))
        self.assertTrue(is_blank(pack(cursor)))
        self.assertTrue(is_blank(pack([black] * 64)))

    def test_a_black_screen_is_flagged_blank(self):
        shot = self.grab(RfbServer(fill=b"\x00\x00\x00\x00"))
        self.assertTrue(shot["blank"])

    def test_the_old_3_3_handshake_works(self):
        server = RfbServer(version=b"RFB 003.003\n")
        shot = self.grab(server)
        self.assertTrue(server.auth_ok)
        self.assertEqual(server.client_requests[0], b"RFB 003.003\n")
        self.assertEqual(shot["width"], 16)

    def test_a_wrong_ticket_fails_without_the_ticket_in_the_message(self):
        server = RfbServer(password="ticket12")
        with self.assertRaises(rfb.RfbError) as cm:
            self.grab(server, password="WRONGone")
        self.assertFalse(server.auth_ok)
        self.assertNotIn("WRONGone", str(cm.exception))
        self.assertIn("refused", str(cm.exception))

    def test_an_encoding_nobody_asked_for_is_refused(self):
        with self.assertRaises(rfb.RfbError):
            self.grab(RfbServer(wrong_encoding=True))


class WebSocketTest(unittest.TestCase):
    def test_upgrade_headers_masking_pings_and_fragments(self):
        server = RfbServer(password="PVEVNC:t")
        seen = {}
        port, t = serve_ws(server, seen)
        stream = ws.open_vnc_websocket("127.0.0.1", port, "p3-hv03", "990001", 5901, "PVEVNC:tick/et+1", "PVEAPIToken=rl@pve!lab=sekrit", False, time.time() + 10, use_tls=False)
        try:
            shot = rfb.screenshot(stream, "PVEVNC:tick/et+1")
        finally:
            stream.close()
        t.join(2)
        self.assertTrue(server.auth_ok, seen)
        self.assertEqual(png.decode_rgb(shot["png"])[2], expected_rgb(server))
        request = seen["request"]
        self.assertTrue(request.startswith("GET /api2/json/nodes/p3-hv03/qemu/990001/vncwebsocket?port=5901&vncticket=PVEVNC%3Atick%2Fet%2B1 HTTP/1.1"), request)
        self.assertIn("Authorization: PVEAPIToken=rl@pve!lab=sekrit", request)
        self.assertIn("Sec-WebSocket-Protocol: binary", request)

    def test_a_refused_upgrade_does_not_echo_the_credentials(self):
        import socket
        import threading
        ls = socket.socket()
        ls.bind(("127.0.0.1", 0))
        ls.listen(1)

        def run():
            c, _ = ls.accept()
            c.recv(4096)
            c.sendall(b"HTTP/1.1 401 No ticket\r\n\r\n")
            c.close()
        threading.Thread(target=run, daemon=True).start()
        with self.assertRaises(ws.WsError) as cm:
            ws.open_vnc_websocket("127.0.0.1", ls.getsockname()[1], "n", "1", 5900, "TICKETVALUE", "PVEAPIToken=u=SECRETVALUE", False, time.time() + 5, use_tls=False)
        self.assertIn("401", str(cm.exception))
        self.assertNotIn("TICKETVALUE", str(cm.exception))
        self.assertNotIn("SECRETVALUE", str(cm.exception))


class ScreenshotOpTest(unittest.TestCase):
    def test_result_carries_the_png_its_hash_and_the_blank_flag(self):
        import base64
        import hashlib
        server = RfbServer()
        port, t = serve_tcp(server)
        out = screenshot({"pve": {"host": "127.0.0.1", "node": "n", "vmid": "1", "vnc_port": port, "ticket": "ticket12"}, "transport": "tcp", "timeout": 10}, None, {})
        t.join(2)
        data = base64.b64decode(out["png_b64"])
        self.assertEqual(hashlib.sha256(data).hexdigest(), out["sha256"])
        self.assertEqual((out["width"], out["height"], out["blank"]), (16, 8, False))

    def test_the_generated_password_not_the_ticket_answers_vnc_auth(self):
        # Proxmox with generate-password=1: the ticket opens the websocket, the generated password is the VNC password (L1 finding)
        server = RfbServer(password="genpw123")
        port, t = serve_tcp(server)
        out = screenshot({"pve": {"host": "127.0.0.1", "node": "n", "vmid": "1", "vnc_port": port, "ticket": "PVEVNC:long-ticket",
                                  "password": "genpw123"}, "transport": "tcp", "timeout": 10}, None, {})
        t.join(2)
        self.assertEqual((out["width"], out["height"]), (16, 8))


if __name__ == "__main__":
    unittest.main()
