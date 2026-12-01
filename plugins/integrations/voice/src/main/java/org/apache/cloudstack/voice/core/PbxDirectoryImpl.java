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
package org.apache.cloudstack.voice.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.spi.PbxDirectory;
import org.apache.cloudstack.voice.yeastar.YeastarConnection;
import org.apache.cloudstack.voice.yeastar.YeastarSession;

import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;

/** The registry of PBX sessions: one cached token per PBX, released at shutdown (DESIGN 1.5). */
public class PbxDirectoryImpl implements PbxDirectory {
    private static final class Entry {
        final YeastarSession session;
        final String credentialsKey;

        Entry(YeastarSession session, String credentialsKey) {
            this.session = session;
            this.credentialsKey = credentialsKey;
        }
    }

    private final Map<Long, Entry> sessions = new ConcurrentHashMap<>();

    @Override
    public YeastarSession get(long pbxId) {
        Row r = VoiceDb.queryOne("SELECT base_url, tls_sha256, api_client_id_enc, api_secret_enc, kind FROM cloud.voice_pbx WHERE id = ? AND removed IS NULL", pbxId);
        if (r == null) {
            throw new CloudRuntimeException("PBX not found");
        }
        if (r.str("api_client_id_enc") == null || r.str("api_secret_enc") == null || r.str("base_url") == null) {
            throw new CloudRuntimeException("This PBX has no API credentials registered");
        }
        // the cache key is the stored ciphertext plus the endpoint, so new credentials or a new pin build a new session
        String key = r.str("base_url") + "|" + r.str("tls_sha256") + "|" + r.str("api_client_id_enc") + "|" + r.str("api_secret_enc");
        Entry e = sessions.get(pbxId);
        if (e != null && e.credentialsKey.equals(key)) {
            return e.session;
        }
        if (e != null) {
            e.session.close();
        }
        YeastarSession s = new YeastarSession(new YeastarConnection(r.str("base_url"), DBEncryptionUtil.decrypt(r.str("api_client_id_enc")),
                DBEncryptionUtil.decrypt(r.str("api_secret_enc")), r.str("tls_sha256")));
        sessions.put(pbxId, new Entry(s, key));
        return s;
    }

    @Override
    public void invalidate(long pbxId) {
        Entry e = sessions.remove(pbxId);
        if (e != null) {
            e.session.close();
        }
    }

    /** Releases every cached token (management server shutdown). */
    public void closeAll() {
        for (Long id : sessions.keySet()) {
            invalidate(id);
        }
    }
}
