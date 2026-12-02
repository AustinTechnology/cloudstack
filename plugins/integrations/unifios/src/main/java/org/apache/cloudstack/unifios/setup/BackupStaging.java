// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.
package org.apache.cloudstack.unifios.setup;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.core.Sql;

import com.cloud.exception.InvalidParameterValueException;

/**
 * Chunked backup upload staging in the database (DESIGN 6.2), so it works on any management server. CloudStack's form limit is 1 MiB, so the file
 * arrives as base64 chunks of at most 700 KiB, in order. {@code last} makes the server verify the size and the sha256.
 */
public class BackupStaging {
    /** Largest base64 chunk the API takes. */
    public static final int MAX_CHUNK_BASE64 = 1_000_000;
    public static final Duration UPLOAD_LIFETIME = Duration.ofHours(24);

    /** The kind from the file extension: {@code .unf} (Network) or {@code .unifi} (console). */
    public static String kindOf(String filename) {
        String f = filename == null ? "" : filename.toLowerCase();
        if (f.endsWith(".unf")) {
            return "unf";
        }
        if (f.endsWith(".unifi")) {
            return "unifi";
        }
        throw new InvalidParameterValueException("A backup file must end in .unf (Network backup) or .unifi (console backup)");
    }

    public static boolean validSha256(String s) {
        return s != null && s.matches("[0-9a-fA-F]{64}");
    }

    /** Starts an upload and returns its uuid. */
    public String begin(long domainId, long accountId, Long userId, String filename, long sizeBytes, String sha256, int maxMb) {
        String kind = kindOf(filename);
        if (filename.length() > 255) {
            throw new InvalidParameterValueException("The file name must be at most 255 characters");
        }
        if (sizeBytes <= 0 || sizeBytes > (long) maxMb * 1024 * 1024) {
            throw new InvalidParameterValueException("The backup must be between 1 byte and " + maxMb + " MiB");
        }
        if (!validSha256(sha256)) {
            throw new InvalidParameterValueException("sha256 must be 64 hexadecimal characters");
        }
        String uuid = UUID.randomUUID().toString();
        Db.insert(Sql.BK_INSERT, uuid, domainId, accountId, userId, filename, kind, sizeBytes, sha256.toLowerCase(), Instant.now().plus(UPLOAD_LIFETIME));
        return uuid;
    }

    public Row find(String uuid) {
        return Db.queryOne(Sql.BK_BY_UUID, uuid);
    }

    /** Stores chunk {@code idx} (0-based, in order). Returns true when this was the last chunk and the file verified. */
    public boolean put(Row upload, int idx, String chunkBase64, boolean last) {
        if (!"uploading".equals(upload.str("state"))) {
            throw new InvalidParameterValueException("This upload is " + upload.str("state") + "; start a new one");
        }
        if (chunkBase64 == null || chunkBase64.length() > MAX_CHUNK_BASE64) {
            throw new InvalidParameterValueException("A chunk must be at most " + MAX_CHUNK_BASE64 + " characters of base64");
        }
        byte[] data;
        try {
            data = Base64.getDecoder().decode(chunkBase64);
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterValueException("The chunk is not valid base64");
        }
        long id = upload.lng("id", 0);
        int have = upload.integer("chunks", 0);
        if (idx != have && idx != have - 1) {
            throw new InvalidParameterValueException("Chunks must arrive in order: expected " + have + " but got " + idx);
        }
        Db.update(Sql.BK_CHUNK_PUT, id, idx, data);
        Row sum = Db.queryOne(Sql.BK_CHUNK_COUNT, id);
        long bytes = sum.lng("bytes", 0);
        long size = upload.lng("size_bytes", 0);
        if (bytes > size) {
            Db.update(Sql.BK_CHUNKS_DELETE_UPLOAD, id);
            Db.update(Sql.BK_SET_CHUNKS, 0, id);
            throw new InvalidParameterValueException("More data arrived than the declared size; start a new upload");
        }
        int chunks = (int) sum.lng("n", 0);
        if (!last) {
            Db.update(Sql.BK_SET_CHUNKS, chunks, id);
            return false;
        }
        if (bytes != size) {
            throw new InvalidParameterValueException("The upload has " + bytes + " bytes but " + size + " were declared");
        }
        if (!sha256Of(id, chunks).equalsIgnoreCase(upload.str("sha256"))) {
            Db.update(Sql.BK_CHUNKS_DELETE_UPLOAD, id);
            Db.update(Sql.BK_SET_CHUNKS, 0, id);
            throw new InvalidParameterValueException("The sha256 of the upload does not match; start a new upload");
        }
        Db.update(Sql.BK_COMPLETE, chunks, id);
        return true;
    }

    String sha256Of(long uploadId, int chunks) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < chunks; i++) {
                Row r = Db.queryOne(Sql.BK_CHUNK_GET, uploadId, i);
                if (r == null) {
                    throw new InvalidParameterValueException("Chunk " + i + " is missing");
                }
                md.update((byte[]) r.get("data"));
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The raw bytes of a complete upload, one chunk read at a time. */
    public InputStream open(long uploadId, int chunks) {
        return new InputStream() {
            private int next = 0;
            private ByteArrayInputStream cur = null;

            private boolean advance() {
                while (cur == null || cur.available() == 0) {
                    if (next >= chunks) {
                        return false;
                    }
                    Row r = Db.queryOne(Sql.BK_CHUNK_GET, uploadId, next++);
                    cur = new ByteArrayInputStream(r == null ? new byte[0] : (byte[]) r.get("data"));
                }
                return true;
            }

            @Override
            public int read() {
                return advance() ? cur.read() : -1;
            }

            @Override
            public int read(byte[] b, int off, int len) {
                if (len == 0) {
                    return 0;
                }
                return advance() ? cur.read(b, off, len) : -1;
            }
        };
    }

    /** The upload has served its create: mark it consumed and drop the bytes. */
    public void consume(long uploadId) {
        Db.update(Sql.BK_CONSUME, uploadId);
        Db.update(Sql.BK_CHUNKS_DELETE_UPLOAD, uploadId);
    }

    /** Expires old uploads and deletes the bytes of every consumed or expired one. */
    public void sweep() {
        Db.update(Sql.BK_EXPIRE);
        Db.update(Sql.BK_CHUNKS_DELETE_DEAD);
    }
}
