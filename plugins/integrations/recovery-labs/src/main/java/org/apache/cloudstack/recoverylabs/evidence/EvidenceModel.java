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

/** Rows of the evidence lane's tables (schema 40-evidence.sql). Plain carriers, no framework. */
public final class EvidenceModel {
    private EvidenceModel() {
    }

    /** A lab worker VM (DESIGN 7.1). The private key is held encrypted; the decrypted key exists only while a request is made. */
    public static class WorkerRow {
        public long id;
        public String uuid;
        public String name;
        public String host;
        public int port = 22;
        public String sshUser = "rlworker";
        public String privateKeyEnc;
        public String publicKey;
        /** The pinned host key, {@code <algorithm> <base64>}; null until the admin pins it. */
        public String hostKey;
        /** The pyz hash the admin allows (and the worker's allowed.sha256 holds). Null means "not set yet". */
        public String pyzSha256;
        /** The hash the worker reported on its last successful test. */
        public String runningPyzSha256;
        public String state = "Pending";
        public String lastResult;
        public Instant lastTested;
        public String capabilities;
        public Instant created;
    }

    /** A stored artefact (an object in the evidence bucket). The hash stays when the object is purged. */
    public static class EvidenceRow {
        public long id;
        public String uuid;
        public Long runId;
        public String runUuid;
        public long domainId;
        public String vmName;
        /** screenshot, file, manifest or report */
        public String kind;
        public String name;
        public String objectKey;
        public String sha256;
        public long size;
        public String contentType;
        public String method;
        /** The artefact's meta map as JSON. */
        public String meta;
        public Instant captured;
        public Instant created;
        public Instant purged;
    }

    /** The single row of rl_evidence_store. The keys are encrypted and never returned. */
    public static class StoreRow {
        public String endpoint;
        public String publicEndpoint;
        public String region = "us-east-1";
        public boolean validateSsl = true;
        public String accessKeyEnc;
        public String secretKeyEnc;
        public String lastResult;
        public Instant lastTested;
        public Instant updated;
    }
}
