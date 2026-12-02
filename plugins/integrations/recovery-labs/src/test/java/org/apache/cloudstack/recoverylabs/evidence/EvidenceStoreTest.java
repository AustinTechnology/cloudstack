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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.apache.cloudstack.recoverylabs.MemRlStore;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.EvidenceRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.StoreRow;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;
import org.junit.Before;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

public class EvidenceStoreTest {
    private MemEvidenceRepo repo;
    private MemObjectStore bucket;
    private StoreSettings settings;
    private EvidenceStoreImpl store;
    private final StringBuilder history = new StringBuilder();
    private final RunRef run = new RunRef(12, "run-uuid-1", 3, 5, 77L, "manual", false);

    private static EvidenceSettings fixed(int run, int failed) {
        return new EvidenceSettings() {
            @Override
            public String bucket() {
                return "recoverylabs-evidence";
            }

            @Override
            public int runDays(long domainId) {
                return run;
            }

            @Override
            public int failedDays(long domainId) {
                return failed;
            }
        };
    }

    @Before
    public void setUp() {
        repo = new MemEvidenceRepo();
        bucket = new MemObjectStore();
        settings = new StoreSettings(repo, fixed(90, 400), (t, u, d, e, f) -> history.append(t).append(':').append(u).append('\n'), (e, p, r, b, a, s, v) -> bucket);
        settings.update("https://rgw.example:443", null, null, true, "AK-fake", "SK-fake", 1L);
        store = new EvidenceStoreImpl(repo, settings, id -> "dom-uuid-" + id);
    }

    private static Artefact art(String name, String type, String body) {
        Artefact a = new Artefact();
        a.name = name;
        a.contentType = type;
        a.data = body.getBytes(StandardCharsets.UTF_8);
        return a;
    }

    @Test
    public void runArtefactsLandUnderTheDocumentedLayoutWithTheirHashes() {
        Artefact shot = art("screenshot.png", "image/png", "PNGDATA");
        StoredRef ref = store.put(run, "web01", shot);
        assertEquals("runs/dom-uuid-5/run-uuid-1/web01/screenshot.png", ref.key);
        assertEquals(Artefact.sha256Of("PNGDATA".getBytes(StandardCharsets.UTF_8)), ref.sha256);
        assertNotNull(bucket.get(ref.key));
        EvidenceRow row = repo.findEvidenceByUuid(ref.id);
        assertEquals("screenshot", row.kind);
        assertEquals(12L, (long) row.runId);
        assertEquals("web01", row.vmName);
        assertEquals(5, row.domainId);
        StoredRef manifest = store.put(run, null, art("manifest.json", "application/json", "{}"));
        assertEquals("a run-level artefact has no VM folder", "runs/dom-uuid-5/run-uuid-1/manifest.json", manifest.key);
        assertEquals("manifest", repo.findEvidenceByUuid(manifest.id).kind);
    }

    @Test
    public void reportsGoUnderReportsAndTheDomain() {
        StoredRef ref = store.putReport(5, "2026-11-acme.html", art("x", "text/html", "<html/>"));
        assertEquals("reports/dom-uuid-5/2026-11-acme.html", ref.key);
        EvidenceRow row = repo.findEvidenceByUuid(ref.id);
        assertEquals("report", row.kind);
        assertNull("a report has no run, so it can never pin a run's artefacts", row.runId);
    }

    @Test
    public void pathSegmentsCannotEscapeTheirFolder() {
        StoredRef ref = store.put(run, "../../etc/pass wd", art("../../x.png", "image/png", "A"));
        assertEquals("runs/dom-uuid-5/run-uuid-1/.._.._etc_pass_wd/.._.._x.png", ref.key);
        assertFalse(ref.key.contains("../"));
        assertEquals("_..", EvidenceStoreImpl.safe(".."));
    }

    @Test
    public void aHashThatDoesNotMatchTheBytesIsRefusedBeforeAnythingIsWritten() {
        Artefact a = art("f", "text/plain", "real");
        a.sha256 = Artefact.sha256Of("something else".getBytes(StandardCharsets.UTF_8));
        try {
            store.put(run, "vm", a);
            fail();
        } catch (EvidenceStoreImpl.IntegrityException e) {
            assertTrue(e.getMessage().contains("changed between"));
        }
        assertTrue(bucket.objects.isEmpty());
        assertTrue(repo.evidence.isEmpty());
    }

    @Test
    public void anEtagThatDoesNotMatchIsAnIntegrityFailure() {
        bucket.etagOverride = "0123456789abcdef0123456789abcdef";
        try {
            store.put(run, "vm", art("f", "text/plain", "real"));
            fail();
        } catch (EvidenceStoreImpl.IntegrityException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("ETag"));
        }
        assertTrue("no row for an object that failed verification", repo.evidence.isEmpty());
    }

    @Test
    public void everyReadRechecksTheHashAndFailsLoudlyOnATamperedObject() {
        StoredRef ref = store.put(run, "vm", art("f.txt", "text/plain", "proof of restore"));
        EvidenceRow row = repo.findEvidenceByUuid(ref.id);
        assertEquals("proof of restore", new String(store.readVerified(row), StandardCharsets.UTF_8));
        bucket.corrupt(ref.key);
        try {
            store.readVerified(row);
            fail();
        } catch (EvidenceStoreImpl.IntegrityException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("recorded hash"));
        }
    }

    @Test
    public void aMissingObjectIsAnErrorNotAnEmptyDownload() {
        StoredRef ref = store.put(run, "vm", art("f.txt", "text/plain", "x"));
        bucket.objects.clear();
        try {
            store.readVerified(repo.findEvidenceByUuid(ref.id));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("missing"));
        }
    }

    @Test
    public void purgeRemovesTheObjectAndKeepsTheRowAndHash() {
        StoredRef ref = store.put(run, "vm", art("f.txt", "text/plain", "x"));
        store.purge(ref);
        assertNull(bucket.get(ref.key));
        EvidenceRow row = repo.findEvidenceByUuid(ref.id);
        assertNotNull(row.purged);
        assertEquals(ref.sha256, row.sha256);
        try {
            store.readVerified(row);
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("purged"));
        }
        store.purge(ref); // idempotent
    }

    @Test
    public void downloadIsPresignedWhenThereIsAPublicEndpointAndNullOtherwise() {
        StoredRef ref = store.put(run, "vm", art("f.txt", "text/plain", "x"));
        assertNull(store.downloadUrl(ref, Duration.ofMinutes(10)));
        bucket.publicEndpoint = "https://public.example";
        assertTrue(store.downloadUrl(ref, Duration.ofMinutes(10)).toString().contains("X-Amz-Expires=600"));
    }

    @Test
    public void theKeysAreWriteOnlyAndABlankKeepsTheStoredOne() {
        StoreRow s = settings.load();
        String access = s.accessKeyEnc;
        assertNotNull(access);
        settings.update(null, "https://public.example/", "default", null, null, "", 1L);
        s = settings.load();
        assertEquals(access, s.accessKeyEnc);
        assertEquals("https://public.example", s.publicEndpoint);
        assertEquals("default", s.region);
        assertFalse("history never carries a key", history.toString().contains("AK-fake") || history.toString().contains("SK-fake"));
        try {
            settings.update("not a url", null, null, null, null, null, 1L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("URL"));
        }
    }

    @Test
    public void testStoreRoundTripsAProbeAndLeavesNothingBehind() {
        StoreRow r = settings.test(1L);
        assertTrue(r.lastResult, r.lastResult.startsWith("OK"));
        assertTrue("the probe object is deleted", bucket.objects.isEmpty());
        bucket.unreachable = true;
        r = settings.test(1L);
        assertTrue(r.lastResult, r.lastResult.startsWith("Failed") && r.lastResult.contains("503"));
    }

    @Test
    public void anUnconfiguredStoreSaysSoAndDoesNotTryToWrite() {
        MemEvidenceRepo empty = new MemEvidenceRepo();
        StoreSettings none = new StoreSettings(empty, fixed(90, 400), (t, u, d, e, f) -> { }, (e, p, r, b, a, s, v) -> bucket);
        assertFalse(none.configured());
        try {
            new EvidenceStoreImpl(empty, none, id -> "d").put(run, "vm", art("f", "text/plain", "x"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("not configured"));
        }
    }

    // ---------------------------------------------------------------- retention

    private RetentionPurger purger(MemRlStore rl, int passedDays, int failedDays, Instant now) {
        return new RetentionPurger(repo, rl, store, fixed(passedDays, failedDays), (t, u, e, d, x) -> history.append(e).append(':').append(d).append('\n'),
                java.time.Clock.fixed(now, ZoneOffset.UTC));
    }

    private Run endedRun(MemRlStore rl, Job job, String result, Instant ended) {
        Run r = new Run();
        r.jobId = job.id;
        r.domainId = 5;
        r.result = result;
        r.ended = ended;
        r.phase = "DONE";
        rl.insertRun(r);
        return r;
    }

    @Test
    public void dailyPurgeFollowsRetentionPolicyPassedFailedAndJobOverride() {
        MemRlStore rl = new MemRlStore();
        Job plain = new Job();
        plain.name = "plain";
        rl.insertJob(plain);
        Job kept = new Job();
        kept.name = "kept";
        kept.retentionDays = 200;
        rl.insertJob(kept);
        Instant ended = Instant.parse("2026-01-01T00:00:00Z");
        Run passed = endedRun(rl, plain, "Verified", ended);
        Run failed = endedRun(rl, plain, "Not verified", ended);
        Run overridden = endedRun(rl, kept, "Verified", ended);
        Run inProgress = endedRun(rl, plain, null, null);
        for (Run r : new Run[] {passed, failed, overridden, inProgress}) {
            store.put(new RunRef(r.id, r.uuid, r.jobId, 5, null, "manual", false), "vm", art("f.txt", "text/plain", "x" + r.id));
        }
        // day 100: the passed run (90 days) is past, the failed run (400) and the job override (200) are not
        RetentionPurger p = purger(rl, 90, 400, ended.plus(Duration.ofDays(100)));
        assertEquals(1, p.purgeExpired());
        assertTrue(repo.liveEvidenceOfRun(passed.id).isEmpty());
        assertFalse(repo.liveEvidenceOfRun(failed.id).isEmpty());
        assertFalse(repo.liveEvidenceOfRun(overridden.id).isEmpty());
        assertFalse("a run still in progress is never purged", repo.liveEvidenceOfRun(inProgress.id).isEmpty());
        assertTrue(history.toString().contains("PURGED"));
        // day 250: the override is past too; the failed run still is not
        assertEquals(1, purger(rl, 90, 400, ended.plus(Duration.ofDays(250))).purgeExpired());
        assertFalse(repo.liveEvidenceOfRun(failed.id).isEmpty());
        // day 401: the failed run goes
        assertEquals(1, purger(rl, 90, 400, ended.plus(Duration.ofDays(401))).purgeExpired());
        assertTrue(repo.liveEvidenceOfRun(failed.id).isEmpty());
        assertEquals("nothing left to purge", 0, purger(rl, 90, 400, ended.plus(Duration.ofDays(900))).purgeExpired());
    }

    @Test
    public void oneObjectThatCannotBeDeletedDoesNotStopTheRest() {
        MemRlStore rl = new MemRlStore();
        Job j = new Job();
        rl.insertJob(j);
        Instant ended = Instant.parse("2026-01-01T00:00:00Z");
        Run r = endedRun(rl, j, "Verified", ended);
        RunRef ref = new RunRef(r.id, r.uuid, j.id, 5, null, "manual", false);
        store.put(ref, "vm", art("a.txt", "text/plain", "a"));
        store.put(ref, "vm", art("b.txt", "text/plain", "b"));
        MemObjectStore flaky = new MemObjectStore() {
            @Override
            public void deleteAllVersions(String key) {
                if (key.endsWith("a.txt")) {
                    throw new CloudRuntimeException("503");
                }
                super.deleteAllVersions(key);
            }
        };
        flaky.objects.putAll(bucket.objects);
        StoreSettings s2 = new StoreSettings(repo, fixed(90, 400), (t, u, e, d, x) -> { }, (e, p, rg, b, a, sk, v) -> flaky);
        s2.update("https://rgw.example", null, null, null, "AK", "SK", 1L);
        EvidenceStoreImpl st2 = new EvidenceStoreImpl(repo, s2, id -> "d");
        RetentionPurger p = new RetentionPurger(repo, rl, st2, fixed(90, 400), (t, u, e, d, x) -> { }, java.time.Clock.fixed(ended.plus(Duration.ofDays(91)), ZoneOffset.UTC));
        assertEquals(1, p.purgeExpired());
        assertEquals("the undeleted one stays live and is retried tomorrow", 1, repo.liveEvidenceOfRun(r.id).size());
    }
}
