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
package org.apache.cloudstack.recoverylabs.evidence;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.StoreRow;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;

/** The evidence store's endpoint and keys (one row), the client built from them, and the connection test. The keys are write-only. */
public class StoreSettings {
    /** Builds the client; replaced in tests. */
    public interface Factory {
        ObjectStoreClient create(String endpoint, String publicEndpoint, String region, String bucket, String accessKey, String secretKey, boolean validateSsl);
    }

    @Inject
    private EvidenceRepo repo;
    @Inject
    private EvidenceSettings settings;
    @Inject
    private HistoryService history;
    private Factory factory = (e, p, r, b, a, s, v) -> new S3ObjectStore(e, p, r, b, a, s, v);
    private ObjectStoreClient cached;
    private String cachedFor;

    public StoreSettings() {
    }

    public StoreSettings(EvidenceRepo repo, EvidenceSettings settings, HistoryService history, Factory factory) {
        this.repo = repo;
        this.settings = settings;
        this.history = history;
        this.factory = factory;
    }

    public StoreRow load() {
        return repo.loadStore();
    }

    public boolean configured() {
        StoreRow s = repo.loadStore();
        return s != null && StringUtils.isNotBlank(s.endpoint) && StringUtils.isNotBlank(s.accessKeyEnc) && StringUtils.isNotBlank(s.secretKeyEnc);
    }

    /**
     * Saves what is given. A blank key keeps the stored one, because the keys are never returned and the form cannot show them. Both keys have to be
     * present after the update.
     */
    public synchronized StoreRow update(String endpoint, String publicEndpoint, String region, Boolean validateSsl, String accessKey, String secretKey,
            Long userId) {
        StoreRow s = repo.loadStore();
        if (s == null) {
            s = new StoreRow();
        }
        if (StringUtils.isNotBlank(endpoint)) {
            s.endpoint = checkUrl(endpoint);
        }
        if (publicEndpoint != null) {
            s.publicEndpoint = StringUtils.isBlank(publicEndpoint) ? null : checkUrl(publicEndpoint);
        }
        if (StringUtils.isNotBlank(region)) {
            s.region = region.trim();
        }
        if (validateSsl != null) {
            s.validateSsl = validateSsl;
        }
        if (StringUtils.isNotBlank(accessKey)) {
            s.accessKeyEnc = DBEncryptionUtil.encrypt(accessKey);
        }
        if (StringUtils.isNotBlank(secretKey)) {
            s.secretKeyEnc = DBEncryptionUtil.encrypt(secretKey);
        }
        s.lastResult = "Changed: test the store again";
        s.lastTested = null;
        repo.saveStore(s);
        cached = null;
        history.record("evidencestore", "evidence-store", "UPDATED", "Evidence store settings updated (endpoint " + s.endpoint + ")", userId);
        return s;
    }

    /** The client for the saved settings and the configured bucket; cached until the settings or the bucket change. */
    public synchronized ObjectStoreClient open() {
        StoreRow s = repo.loadStore();
        if (s == null || StringUtils.isAnyBlank(s.endpoint, s.accessKeyEnc, s.secretKeyEnc)) {
            throw new CloudRuntimeException("The evidence store is not configured: set the endpoint and keys with updateRecoveryLabEvidenceStore");
        }
        String bucket = settings.bucket();
        String stamp = bucket + "|" + s.updated;
        if (cached == null || !stamp.equals(cachedFor)) {
            cached = factory.create(s.endpoint, s.publicEndpoint, s.region, bucket, DBEncryptionUtil.decrypt(s.accessKeyEnc),
                    DBEncryptionUtil.decrypt(s.secretKeyEnc), s.validateSsl);
            cachedFor = stamp;
        }
        return cached;
    }

    /** Bucket reachable, keys accepted, and a write-read-delete round trip of a small probe object with its hash checked. */
    public StoreRow test(Long userId) {
        StoreRow s = repo.loadStore();
        String result;
        try {
            ObjectStoreClient c = open();
            c.checkBucket();
            String key = "probe/" + UUID.randomUUID();
            byte[] body = ("recovery labs evidence store probe " + Instant.now()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            c.put(key, body, "text/plain");
            byte[] back = c.get(key);
            c.deleteAllVersions(key);
            if (back == null || !Arrays.equals(body, back)) {
                throw new CloudRuntimeException("The probe object read back differently from what was written");
            }
            result = "OK: bucket " + settings.bucket() + " accepts write, read and delete" + (c.hasPublicEndpoint() ? "; presigned downloads available"
                    : "; no public endpoint, downloads are streamed by the management server");
        } catch (RuntimeException e) {
            result = "Failed: " + StringUtils.abbreviate(e.getMessage(), 900);
        }
        if (s != null) {
            s.lastResult = result;
            s.lastTested = Instant.now();
            repo.saveStore(s);
        }
        history.record("evidencestore", "evidence-store", "TESTED", result, userId);
        return s;
    }

    static String checkUrl(String u) {
        String x = u.trim();
        if (!x.matches("https?://[^\\s/]+(/.*)?")) {
            throw new IllegalArgumentException("An endpoint is a URL such as https://rgw.example:443");
        }
        return StringUtils.removeEnd(x, "/");
    }
}
