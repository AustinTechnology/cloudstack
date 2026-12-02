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
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from rlw import des, png  # noqa: E402


class DesTest(unittest.TestCase):
    def test_published_vectors(self):
        h = bytes.fromhex
        self.assertEqual(des.encrypt_block(h("133457799BBCDFF1"), h("0123456789ABCDEF")).hex().upper(), "85E813540F0AB405")
        self.assertEqual(des.encrypt_block(h("0000000000000000"), h("0000000000000000")).hex().upper(), "8CA64DE9C1B123A7")
        self.assertEqual(des.encrypt_block(h("FFFFFFFFFFFFFFFF"), h("FFFFFFFFFFFFFFFF")).hex().upper(), "7359B2163E4EDC58")
        self.assertEqual(des.encrypt_block(h("0101010101010101"), h("95F8A5E5DD31D900")).hex().upper(), "8000000000000000")
        self.assertEqual(des.encrypt_block(h("3000000000000000"), h("1000000000000001")).hex().upper(), "958E6E627A05557B")

    def test_vnc_key_bits_are_reversed_and_only_eight_characters_count(self):
        challenge = bytes(range(16))
        self.assertEqual(des.vnc_response("abcdefgh", challenge), des.vnc_response("abcdefghIGNORED", challenge))
        self.assertNotEqual(des.vnc_response("abcdefgh", challenge), des.vnc_response("abcdefgi", challenge))
        # key byte 0x01 reversed is 0x80: "\x01" as a password equals the raw key 80 00 00 ...
        self.assertEqual(des.vnc_response("\x01", challenge)[:8], des.encrypt_block(bytes([0x80]) + bytes(7), challenge[:8]))


class PngTest(unittest.TestCase):
    def test_round_trip(self):
        w, h = 5, 3
        px = bytearray()
        for i in range(w * h):
            px += bytes([i, 255 - i, 7 * i % 256, 0])  # B, G, R, x
        out = png.encode_bgrx(w, h, bytes(px))
        self.assertEqual(png.decode_rgb(out), (w, h, b"".join(bytes([7 * i % 256, 255 - i, i]) for i in range(w * h))))


if __name__ == "__main__":
    unittest.main()
