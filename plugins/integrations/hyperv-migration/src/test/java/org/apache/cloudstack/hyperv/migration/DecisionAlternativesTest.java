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
package org.apache.cloudstack.hyperv.migration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.Test;

public class DecisionAlternativesTest {
    private static Map<String, Object> pending(Object alternatives) {
        return alternatives == null ? Map.of("decision", "start_cutover") : Map.of("decision", "start_cutover", "alternatives", alternatives);
    }

    @Test public void alternativesAreKnownDecisionsOnly() {
        assertEquals(List.of("rollback"), JobCatalog.alternatives(pending(List.of("rollback"))));
        assertEquals(List.of(), JobCatalog.alternatives(pending(null)));
        assertThrows(IllegalStateException.class, () -> JobCatalog.alternatives(pending(List.of("rm_rf"))));
        assertThrows(IllegalStateException.class, () -> JobCatalog.alternatives(pending(List.of("start_cutover"))));
        assertThrows(IllegalStateException.class, () -> JobCatalog.alternatives(pending(List.of("rollback", "rollback"))));
        assertThrows(IllegalStateException.class, () -> JobCatalog.alternatives(pending("rollback")));
    }

    @Test public void anAlternativeAnswersThePendingDecisionOnlyAtTheSameRevision() {
        Map<String, Object> row = Map.of("revision", 3, "pending_decision", pending(List.of("rollback")));
        assertEquals("start_cutover", JobCatalog.pendingFor(row, "rollback", 3));
        assertEquals("start_cutover", JobCatalog.pendingFor(row, "start_cutover", 3));
        assertThrows(IllegalStateException.class, () -> JobCatalog.pendingFor(row, "rollback", 2));
        assertThrows(IllegalStateException.class, () -> JobCatalog.pendingFor(row, "finalize", 3));
    }

    @Test public void resumeWorkerAlwaysCarriesCredentialsAndASynchronousConflictIsNotProofOfNoChange() {
        assertTrue(MigrationOrchestrator.needsCredentials("resume_worker"));
        assertFalse(MigrationOrchestrator.needsCredentials("ack_finished"));
        assertTrue(MigrationOrchestrator.nothingChanged("prepare", "conflict"));
        assertFalse(MigrationOrchestrator.nothingChanged("rollback_cancel", "conflict"));
        assertFalse(MigrationOrchestrator.nothingChanged("accept_boot", "conflict"));
        assertTrue(MigrationOrchestrator.nothingChanged("accept_boot", "stale_revision"));
        assertFalse(MigrationOrchestrator.nothingChanged("prepare", "internal_error"));
    }
}
