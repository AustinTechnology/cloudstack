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
"""One framebuffer grab over RFB 3.3/3.7/3.8 with Raw encoding (DESIGN 7.2).

The worker asks for 32-bit true colour, one Raw encoding and one full non-incremental update, then writes a PNG. The VNC password is the one
Proxmox generated with `generate-password=1` (or, on an older Proxmox, the `vncproxy` ticket). Nothing here logs or returns the password.
"""
import collections
import struct
import time

from . import des
from .png import encode_bgrx

MAX_PIXELS = 16 * 1000 * 1000


class RfbError(Exception):
    pass


def _handshake(stream, password):
    version = stream.read(12)
    if not version.startswith(b"RFB "):
        raise RfbError("the peer does not speak RFB")
    minor = int(version[8:11]) if version[8:11].isdigit() else 3
    use_minor = 8 if minor >= 8 else (7 if minor == 7 else 3)
    stream.write(b"RFB 003.00%d\n" % use_minor)
    if use_minor == 3:
        sec = struct.unpack(">I", stream.read(4))[0]
        if sec == 0:
            raise RfbError("the server refused the connection: " + _reason(stream))
        types = [sec]
    else:
        count = stream.read(1)[0]
        if count == 0:
            raise RfbError("the server refused the connection: " + _reason(stream))
        types = list(stream.read(count))
    if 2 in types:
        chosen = 2
    elif 1 in types:
        chosen = 1
    else:
        raise RfbError("no supported security type (offered %s)" % types)
    if use_minor != 3:
        stream.write(bytes([chosen]))
    if chosen == 2:
        stream.write(des.vnc_response(password, stream.read(16)))
    if use_minor != 3 or chosen == 2:
        result = struct.unpack(">I", stream.read(4))[0]
        if result != 0:
            raise RfbError("VNC authentication failed (the ticket was refused)")


def _reason(stream):
    n = struct.unpack(">I", stream.read(4))[0]
    return stream.read(min(n, 200)).decode("latin-1", "replace")


def grab(stream, password):
    """@return (width, height, BGRX pixels, how many pixels the server actually sent)"""
    _handshake(stream, password)
    stream.write(b"\x01")  # ClientInit: shared
    width, height = struct.unpack(">HH", stream.read(4))
    stream.read(16)  # the server's pixel format: we set our own
    name_len = struct.unpack(">I", stream.read(4))[0]
    stream.read(min(name_len, 4096))
    if width * height == 0 or width * height > MAX_PIXELS:
        raise RfbError("unsupported screen size %dx%d" % (width, height))
    # SetPixelFormat: 32 bpp, depth 24, little endian, true colour, 8 bits each, red<<16 green<<8 blue
    stream.write(struct.pack(">BxxxBBBBHHHBBBxxx", 0, 32, 24, 0, 1, 255, 255, 255, 16, 8, 0))
    stream.write(struct.pack(">BxHi", 2, 1, 0))  # SetEncodings: Raw
    stream.write(struct.pack(">BBHHHH", 3, 0, 0, 0, width, height))  # a full, non-incremental update
    fb = bytearray(width * height * 4)
    received = 0
    while received < width * height:
        mtype = stream.read(1)[0]
        if mtype == 0:
            stream.read(1)
            for _ in range(struct.unpack(">H", stream.read(2))[0]):
                x, y, w, h, enc = struct.unpack(">HHHHi", stream.read(12))
                if enc != 0:
                    raise RfbError("the server sent encoding %d, which was not requested" % enc)
                if x + w > width or y + h > height:
                    raise RfbError("a rectangle lies outside the screen")
                row_bytes = w * 4
                for r in range(h):
                    off = ((y + r) * width + x) * 4
                    fb[off:off + row_bytes] = stream.read(row_bytes)
                received += w * h
        elif mtype == 1:
            first, count = struct.unpack(">xHH", stream.read(5))
            stream.read(count * 6)
        elif mtype == 2:
            pass
        elif mtype == 3:
            stream.read(3)
            n = struct.unpack(">I", stream.read(4))[0]
            stream.read(min(n, 1 << 20))
        else:
            raise RfbError("unknown server message %d" % mtype)
    return width, height, bytes(fb), received


CURSOR_PIXELS = 256  # a block cursor is 9x16 = 144 pixels; one line of text is several hundred


def is_blank(pixels):
    """True when the screen is one colour, or two where the second covers no more than a cursor: the console showed nothing.
    A text console is two colours too (grey text on black), so the colour count alone would call every login prompt blank (L1, PVE 9.1)."""
    counts = collections.Counter(memoryview(pixels).cast("I"))
    if len(counts) == 1:
        return True
    return len(counts) == 2 and min(counts.values()) <= CURSOR_PIXELS


def screenshot(stream, password):
    width, height, pixels, _ = grab(stream, password)
    png = encode_bgrx(width, height, pixels)
    return {"png": png, "width": width, "height": height, "blank": is_blank(pixels)}
