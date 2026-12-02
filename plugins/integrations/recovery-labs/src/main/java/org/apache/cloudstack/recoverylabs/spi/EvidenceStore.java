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
package org.apache.cloudstack.recoverylabs.spi;

import java.net.URI;
import java.time.Duration;

import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;

/** Evidence lane: the private RGW bucket (DESIGN 7.4). The artefact hash is re-verified on every read. */
public interface EvidenceStore {
    /** Stores an artefact under {@code runs/<domain>/<run>/<vm>/<name>}; {@code vmName} is null for run-level artefacts such as the manifest. */
    StoredRef put(RunRef run, String vmName, Artefact artefact);

    /** Stores a report (reports lane) under {@code reports/<domain uuid>/<name>} in the same bucket. Reports carry hashes and never pin artefacts. */
    StoredRef putReport(long domainId, String name, Artefact artefact);

    URI downloadUrl(StoredRef ref, Duration ttl);

    void purge(StoredRef ref);
}
