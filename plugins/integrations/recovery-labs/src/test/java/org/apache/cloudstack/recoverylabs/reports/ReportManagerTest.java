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
package org.apache.cloudstack.recoverylabs.reports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.List;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportDownloadResponse;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportResponse;
import org.junit.Test;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;

/** The four commands' rules: who sees what, what only a Root Admin may do, and how a failure reaches the caller. */
public class ReportManagerTest {
    private final Fixture f = new Fixture();
    private final RlAccess access = mock(RlAccess.class);
    private final DomainDao domains = mock(DomainDao.class);
    private final ReportManagerImpl mgr;

    public ReportManagerTest() {
        DomainVO d = mock(DomainVO.class);
        when(d.getUuid()).thenReturn("dom-uuid-7");
        when(d.getName()).thenReturn("ACME");
        when(domains.findById(Fixture.DOMAIN)).thenReturn(d);
        when(access.callerUserId()).thenReturn(11L);
        mgr = new ReportManagerImpl(f.rl, f.store, f.names, access, domains, f.engine);
    }

    private static String field(Object o, String name) throws Exception {
        Field fl = o.getClass().getDeclaredField(name);
        fl.setAccessible(true);
        Object v = fl.get(o);
        return v == null ? null : v.toString();
    }

    private ReportRow failedReport() {
        f.halo.mode = Mode.DRYRUN;
        Run r = f.run(f.job, "Not verified", "2026-12-02T16:10:00Z", false, "dc01|UNHEALTHY|boom");
        return f.finish(r);
    }

    private void asAdmin() {
        when(access.isRootAdmin()).thenReturn(true);
        when(access.mayRead(anyLong())).thenReturn(true);
    }

    private void asCustomer(boolean mayRead) {
        when(access.isRootAdmin()).thenReturn(false);
        when(access.mayRead(Fixture.DOMAIN)).thenReturn(mayRead);
        if (!mayRead) {
            doThrow(new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Recovery Labs is not enabled for this domain")).when(access).requireRead(Fixture.DOMAIN);
        }
    }

    private static void refused(Runnable r, ApiErrorCode code) {
        try {
            r.run();
            fail("expected " + code);
        } catch (ServerApiException e) {
            assertEquals(code, e.getErrorCode());
        }
    }

    @Test
    public void aRootAdminSeesTheHaloNoteAndTheBucketKey() throws Exception {
        ReportRow row = failedReport();
        asAdmin();
        List<RecoveryLabReportResponse> out = mgr.listReports(null, null, null, null, null);
        assertEquals(1, out.size());
        RecoveryLabReportResponse r = out.get(0);
        assertEquals(row.uuid, field(r, "id"));
        assertEquals("dom-uuid-7", field(r, "domainId"));
        assertEquals("ACME", field(r, "domain"));
        assertEquals("Acme Pty Ltd", field(r, "haloClientName"));
        assertEquals("nightly", field(r, "verificationJobName"));
        assertNotNull(field(r, "verificationJobId"));
        assertEquals(row.runUuid, field(r, "runId"));
        assertEquals("dry_run", field(r, "haloNoteState"));
        assertEquals("dry run: nothing sent", field(r, "haloNoteDetail"));
        assertTrue(field(r, "haloNoteText").contains("Austin Cloud"));
        assertEquals(row.objectKey, field(r, "objectKey"));
        assertEquals(row.sha256, field(r, "sha256"));
        assertEquals("Not verified", field(r, "result"));
    }

    @Test
    public void aCustomerSeesTheirReportsButNeverTheHaloNoteOrTheBucketKey() throws Exception {
        failedReport();
        asCustomer(true);
        List<RecoveryLabReportResponse> out = mgr.listReports(null, null, null, null, null);
        assertEquals(1, out.size());
        RecoveryLabReportResponse r = out.get(0);
        assertNotNull(field(r, "sha256"));
        assertNull(field(r, "haloNoteState"));
        assertNull(field(r, "haloNoteText"));
        assertNull(field(r, "haloNoteDetail"));
        assertNull(field(r, "haloTicketId"));
        assertNull(field(r, "objectKey"));
    }

    @Test
    public void aCustomerWhoMayNotReadSeesNothing() {
        failedReport();
        asCustomer(false);
        assertTrue(mgr.listReports(null, null, null, null, null).isEmpty());
    }

    @Test
    public void listFiltersByIdRunKindDomainAndPeriod() {
        ReportRow a = failedReport();
        f.engine.generateMonthly(Fixture.DOMAIN, "2026-11", "manual", 1L);
        asAdmin();
        assertEquals(2, mgr.listReports(null, null, null, null, null).size());
        assertEquals(1, mgr.listReports(a.uuid, null, null, null, null).size());
        assertEquals(1, mgr.listReports(null, a.runUuid, null, null, null).size());
        assertEquals(1, mgr.listReports(null, null, "monthly", null, "2026-11").size());
        assertEquals(0, mgr.listReports(null, null, "monthly", null, "2026-10").size());
        assertEquals(2, mgr.listReports(null, null, null, Fixture.DOMAIN, null).size());
        assertEquals(0, mgr.listReports(null, null, null, 99L, null).size());
        refused(() -> mgr.listReports(null, null, "weekly", null, null), ApiErrorCode.PARAM_ERROR);
        refused(() -> mgr.listReports(null, null, null, null, "2026"), ApiErrorCode.PARAM_ERROR);
    }

    @Test
    public void generateAndSendAreForARootAdminOnly() {
        ReportRow row = failedReport();
        ServerApiException denied = new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Root Admin may do this");
        doThrow(denied).when(access).requireRootAdmin();
        refused(() -> mgr.generate(row.runUuid, null, null), ApiErrorCode.ACCOUNT_ERROR);
        refused(() -> mgr.sendToHalo(row.uuid), ApiErrorCode.ACCOUNT_ERROR);
        assertEquals(1, f.store.all().size());
    }

    @Test
    public void generateWritesANewRowForARunOrAMonth() throws Exception {
        ReportRow row = failedReport();
        asAdmin();
        RecoveryLabReportResponse again = mgr.generate(row.runUuid, null, null);
        assertEquals("manual", field(again, "trigger"));
        assertTrue(!row.uuid.equals(field(again, "id")));
        RecoveryLabReportResponse month = mgr.generate(null, Fixture.DOMAIN, "2026-11");
        assertEquals("monthly", field(month, "kind"));
        assertEquals("2026-11", field(month, "period"));
        RecoveryLabReportResponse last = mgr.generate(null, Fixture.DOMAIN, null);
        assertEquals("the default is last month in AWST", Periods.previous(java.time.Instant.now()), field(last, "period"));
        assertEquals(4, f.store.all().size());
    }

    @Test
    public void generateRefusesWithTheRightErrorCode() {
        asAdmin();
        refused(() -> mgr.generate(null, null, null), ApiErrorCode.PARAM_ERROR);
        refused(() -> mgr.generate("no-such-run", null, null), ApiErrorCode.PARAM_ERROR);
        refused(() -> mgr.generate(null, 99L, "2026-11"), ApiErrorCode.PARAM_ERROR);
        refused(() -> mgr.generate(null, Fixture.DOMAIN, "2026-1"), ApiErrorCode.PARAM_ERROR);
        Run dry = f.run(f.job, "Not verified", "2026-12-02T16:10:00Z", true, "dc01|PENDING");
        refused(() -> mgr.generate(dry.uuid, null, null), ApiErrorCode.PARAM_ERROR);
        Run busy = f.run(f.job, null, "2026-12-02T16:10:00Z", false, "dc01|PENDING");
        busy.phase = "RESTORING";
        f.rl.saveRun(busy);
        refused(() -> mgr.generate(busy.uuid, null, null), ApiErrorCode.UNSUPPORTED_ACTION_ERROR);
    }

    @Test
    public void downloadNeedsReadAccessAndOnlyAnAdminGetsTheObjectUrl() {
        ReportRow row = failedReport();
        asAdmin();
        RecoveryLabReportDownloadResponse a = mgr.download(row.uuid);
        assertNotNull(a.getContentType());
        assertTrue(a.getUrl().startsWith("https://rgw.example.test/reports/"));
        assertTrue(a.getContent().contains("Acme Pty Ltd"));
        asCustomer(true);
        RecoveryLabReportDownloadResponse c = mgr.download(row.uuid);
        assertNull("the object URL is for a Root Admin", c.getUrl());
        assertTrue(c.getContent().contains("Acme Pty Ltd"));
        asCustomer(false);
        refused(() -> mgr.download(row.uuid), ApiErrorCode.UNSUPPORTED_ACTION_ERROR);
        refused(() -> mgr.download("nope"), ApiErrorCode.PARAM_ERROR);
    }

    @Test
    public void aTamperedReportIsRefusedAtTheApi() {
        ReportRow row = failedReport();
        asAdmin();
        f.store.rows.get(row.id).body = "<html>edited</html>";
        refused(() -> mgr.download(row.uuid), ApiErrorCode.UNSUPPORTED_ACTION_ERROR);
    }

    @Test
    public void sendToHaloResendsAndReturnsTheNewState() throws Exception {
        ReportRow row = failedReport();
        asAdmin();
        f.halo.mode = Mode.LIVE;
        RecoveryLabReportResponse r = mgr.sendToHalo(row.uuid);
        assertEquals("sent", field(r, "haloNoteState"));
        assertEquals("9001", field(r, "haloTicketId"));
        refused(() -> mgr.sendToHalo("nope"), ApiErrorCode.PARAM_ERROR);
    }

    @Test
    public void theListenerHandsTheRunToTheEngineAndIgnoresADryRun() {
        Run r = f.run(f.job, "Verified", "2026-12-02T16:10:00Z", false, "dc01|HEALTHY");
        mgr.finished(f.ref(r), "Verified", true);
        assertEquals(1, f.store.all().size());
        Run dry = f.run(f.job, "Not verified", "2026-12-02T16:10:00Z", true, "dc01|PENDING");
        mgr.finished(f.ref(dry), "Not verified", true);
        assertEquals(1, f.store.all().size());
        assertFalse(f.store.all().isEmpty());
    }
}
