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

import java.net.URI;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.LongFunction;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.EvidenceRow;
import org.apache.cloudstack.recoverylabs.spi.EvidenceStore;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;
import org.apache.commons.lang3.StringUtils;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The evidence bucket (DESIGN 7.4): {@code runs/<domain uuid>/<run uuid>/<vm>/<artefact>} for a run, {@code reports/<domain uuid>/<name>} for a report.
 * Every artefact has its SHA-256 in {@code rl_evidence}; it is checked before the upload, the store's ETag is checked after it, and every read checks
 * it again and fails loudly on a mismatch. A report never pins artefacts: purging an artefact keeps its row and hash, and only the object goes.
 */
public class EvidenceStoreImpl implements EvidenceStore {
    private static final ObjectMapper JSON = new ObjectMapper();

    /** A stored object whose bytes no longer match the hash recorded when it was written. */
    public static class IntegrityException extends CloudRuntimeException {
        public IntegrityException(String message) {
            super(message);
        }
    }

    @Inject
    private EvidenceRepo repo;
    @Inject
    private StoreSettings storeSettings;
    @Inject
    private DomainDao domainDao;
    private LongFunction<String> domainUuid;

    public EvidenceStoreImpl() {
    }

    public EvidenceStoreImpl(EvidenceRepo repo, StoreSettings storeSettings, LongFunction<String> domainUuid) {
        this.repo = repo;
        this.storeSettings = storeSettings;
        this.domainUuid = domainUuid;
    }

    private String domainUuid(long domainId) {
        if (domainUuid != null) {
            return domainUuid.apply(domainId);
        }
        Domain d = domainDao.findById(domainId);
        if (d == null) {
            throw new CloudRuntimeException("Unknown domain " + domainId + " for the evidence key");
        }
        return d.getUuid();
    }

    /** A path segment that cannot climb out of its folder or carry a separator. */
    static String safe(String s) {
        String x = StringUtils.defaultString(s).replaceAll("[^A-Za-z0-9._-]", "_");
        x = StringUtils.abbreviate(x, 120);
        return x.matches("\\.*") ? "_" + x : x;
    }

    static String runKey(String domainUuid, String runUuid, String vmName, String name) {
        return "runs/" + domainUuid + "/" + runUuid + "/" + (vmName == null ? "" : safe(vmName) + "/") + safe(name);
    }

    static String kindOf(Artefact a) {
        if (a.meta.containsKey("kind")) {
            return a.meta.get("kind");
        }
        if ("manifest.json".equals(a.name)) {
            return "manifest";
        }
        if (a.contentType != null && a.contentType.startsWith("image/")) {
            return "screenshot";
        }
        return a.meta.containsKey("path") ? "file" : "artefact";
    }

    private static void verify(Artefact a) {
        String actual = Artefact.sha256Of(a.data);
        if (a.sha256 != null && !a.sha256.equalsIgnoreCase(actual)) {
            throw new IntegrityException("Artefact " + a.name + " changed between the collector and the store: hash " + a.sha256 + " but the bytes hash to " + actual);
        }
        a.sha256 = actual;
    }

    private StoredRef write(EvidenceRow row, Artefact a) {
        verify(a);
        ObjectStoreClient c = storeSettings.open();
        String etag = c.put(row.objectKey, a.data, a.contentType);
        if (etag != null && etag.matches("[0-9a-fA-F]{32}") && !etag.equalsIgnoreCase(md5(a.data))) {
            throw new IntegrityException("The evidence store's ETag for " + row.objectKey + " does not match the bytes that were sent");
        }
        row.sha256 = a.sha256;
        row.size = a.data.length;
        row.contentType = a.contentType;
        row.name = a.name;
        row.captured = a.captured == null ? Instant.now() : a.captured;
        row.method = a.meta.get("method");
        row.kind = kindOf(a);
        Map<String, String> meta = new TreeMap<>(a.meta);
        try {
            row.meta = JSON.writeValueAsString(meta);
        } catch (JsonProcessingException e) {
            row.meta = null;
        }
        repo.insertEvidence(row);
        StoredRef ref = new StoredRef();
        ref.id = row.uuid;
        ref.key = row.objectKey;
        ref.sha256 = row.sha256;
        ref.size = row.size;
        ref.captured = row.captured;
        return ref;
    }

    @Override
    public StoredRef put(RunRef run, String vmName, Artefact artefact) {
        if (StringUtils.isBlank(artefact.name)) {
            throw new IllegalArgumentException("An artefact needs a name");
        }
        EvidenceRow row = new EvidenceRow();
        row.runId = run.id;
        row.runUuid = run.uuid;
        row.domainId = run.domainId;
        row.vmName = vmName;
        row.objectKey = runKey(domainUuid(run.domainId), run.uuid, vmName, artefact.name);
        return write(row, artefact);
    }

    @Override
    public StoredRef putReport(long domainId, String name, Artefact artefact) {
        artefact.name = name;
        EvidenceRow row = new EvidenceRow();
        row.domainId = domainId;
        row.objectKey = "reports/" + domainUuid(domainId) + "/" + safe(name);
        artefact.meta.put("kind", "report");
        return write(row, artefact);
    }

    /** A presigned URL on the public endpoint, or null when there is none and the caller must stream the bytes through {@link #readVerified}. */
    @Override
    public URI downloadUrl(StoredRef ref, Duration ttl) {
        return storeSettings.open().presignGet(ref.key, ttl);
    }

    /** The object's bytes with the recorded hash checked. Throws {@link IntegrityException} when they differ and a plain error when it is gone. */
    public byte[] readVerified(EvidenceRow row) {
        if (row.purged != null) {
            throw new CloudRuntimeException("The evidence " + row.name + " was purged at the end of its retention; its hash " + row.sha256 + " is kept");
        }
        byte[] data = storeSettings.open().get(row.objectKey);
        if (data == null) {
            throw new CloudRuntimeException("The evidence object " + row.objectKey + " is missing from the store");
        }
        String actual = Artefact.sha256Of(data);
        if (!actual.equalsIgnoreCase(row.sha256)) {
            throw new IntegrityException("Evidence " + row.name + " does not match its recorded hash (expected " + row.sha256 + ", read " + actual + ")");
        }
        return data;
    }

    @Override
    public void purge(StoredRef ref) {
        EvidenceRow row = repo.findEvidenceByUuid(ref.id);
        if (row != null) {
            purge(row);
        }
    }

    /** Removes every version of the object, then marks the row. The hash stays. */
    public void purge(EvidenceRow row) {
        if (row.purged != null) {
            return;
        }
        storeSettings.open().deleteAllVersions(row.objectKey);
        repo.markPurged(row.id);
    }

    private static String md5(byte[] data) {
        try {
            return SigV4.hex(MessageDigest.getInstance("MD5").digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
