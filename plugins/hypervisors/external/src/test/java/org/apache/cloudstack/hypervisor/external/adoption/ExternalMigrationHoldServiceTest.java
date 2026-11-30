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
package org.apache.cloudstack.hypervisor.external.adoption;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.vm.MigrationHoldService.Hold;

/**
 * The hold's SQL against a real MariaDB/MySQL, because its guarantees are row locks and transactions that no mock
 * can show. Skipped unless -Dhvmig.test.jdbc=jdbc:mariadb://host/db -Dhvmig.test.user=.. -Dhvmig.test.password=..
 * is given. The tables the hold reads from CloudStack are created here with only the columns it uses.
 */
public class ExternalMigrationHoldServiceTest {
    static final String VM_UUID = "11111111-1111-4111-8111-111111111111";
    static final String OTHER_UUID = "22222222-2222-4222-8222-222222222222";
    static final String JOB = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    static final String JOB2 = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    static final long VM = 7;

    String url, user, password;
    TestService service;

    /** Runs the production SQL on a plain JDBC connection; one transaction per call. */
    class TestService extends ExternalMigrationHoldService {
        volatile boolean lockBusy;
        volatile boolean failNextCommit;

        @Override
        <T> T tx(SqlWork<T> work) {
            try (Connection c = DriverManager.getConnection(url, user, password)) {
                c.setAutoCommit(false);
                try {
                    T result = work.run(c);
                    if (failNextCommit) {
                        failNextCommit = false;
                        throw new IllegalStateException("simulated crash before commit");
                    }
                    c.commit();
                    return result;
                } catch (RuntimeException | SQLException e) {
                    c.rollback();
                    if (e instanceof SQLException) {
                        throw new CloudRuntimeException("database", e);
                    }
                    throw (RuntimeException) e;
                }
            } catch (SQLException e) {
                throw new CloudRuntimeException("database", e);
            }
        }

        @Override
        boolean instanceLockBusy(long vmId) {
            return lockBusy;
        }
    }

    void sql(String... statements) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, user, password); Statement s = c.createStatement()) {
            for (String statement : statements) {
                s.execute(statement);
            }
        }
    }

    long scalar(String query) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, user, password); Statement s = c.createStatement(); ResultSet r = s.executeQuery(query)) {
            return r.next() ? r.getLong(1) : -1;
        }
    }

    @Before
    public void setUp() throws Exception {
        url = System.getProperty("hvmig.test.jdbc");
        user = System.getProperty("hvmig.test.user");
        password = System.getProperty("hvmig.test.password");
        Assume.assumeNotNull(url);
        for (String driver : new String[] {"com.mysql.cj.jdbc.Driver", "org.mariadb.jdbc.Driver"}) {
            try {
                Class.forName(driver);
            } catch (ClassNotFoundException e) {
                // the other one may be there
            }
        }
        sql("DROP TABLE IF EXISTS external_vm_migration_holds", "DROP TABLE IF EXISTS external_migration_source_guards",
                "DROP TABLE IF EXISTS vm_instance_details", "DROP TABLE IF EXISTS async_job", "DROP TABLE IF EXISTS vm_work_job",
                "DROP TABLE IF EXISTS volumes", "DROP TABLE IF EXISTS op_it_work", "DROP TABLE IF EXISTS op_ha_work",
                "DROP TABLE IF EXISTS external_adoption_claims", "DROP TABLE IF EXISTS vm_instance",
                "CREATE TABLE vm_instance (id BIGINT UNSIGNED PRIMARY KEY, uuid VARCHAR(40), ha_enabled TINYINT(1) NOT NULL DEFAULT 0, hypervisor_type VARCHAR(32), "
                        + "type VARCHAR(32), state VARCHAR(32), host_id BIGINT NULL, last_host_id BIGINT NULL, pod_id BIGINT NULL, removed DATETIME NULL)",
                "CREATE TABLE vm_instance_details (id BIGINT AUTO_INCREMENT PRIMARY KEY, vm_id BIGINT, name VARCHAR(255), value VARCHAR(255))",
                "CREATE TABLE async_job (id BIGINT AUTO_INCREMENT PRIMARY KEY, job_status INT NOT NULL DEFAULT 0, instance_type VARCHAR(64), instance_id BIGINT, removed DATETIME NULL)",
                "CREATE TABLE vm_work_job (id BIGINT PRIMARY KEY, vm_instance_id BIGINT)",
                "CREATE TABLE volumes (id BIGINT PRIMARY KEY, instance_id BIGINT NULL)",
                "CREATE TABLE op_it_work (id VARCHAR(40) PRIMARY KEY, instance_id BIGINT, step CHAR(32))",
                "CREATE TABLE op_ha_work (id BIGINT AUTO_INCREMENT PRIMARY KEY, instance_id BIGINT, step CHAR(32))",
                "CREATE TABLE external_adoption_claims (id VARCHAR(36) PRIMARY KEY, proxmox_cluster VARCHAR(255), proxmox_vmid INT, state VARCHAR(32), "
                        + "operation_lease_id VARCHAR(36) NULL, cloudstack_vm_ref VARCHAR(255) NULL)",
                "INSERT INTO vm_instance (id,uuid,ha_enabled,hypervisor_type,type,state,host_id,last_host_id,pod_id) VALUES (" + VM + ",'" + VM_UUID + "',1,'External','User','Running',100,100,1)",
                "INSERT INTO vm_instance_details (vm_id,name,value) VALUES (" + VM + ",'External:proxmox_vmid','41'),(" + VM + ",'External:proxmox_cluster','atclu01')");
        service = new TestService();
        service.applySchema();
        service.applySchema(); // idempotent
    }

    long ha() throws SQLException {
        return scalar("SELECT ha_enabled FROM vm_instance WHERE id=" + VM);
    }

    // ---- acquire ---------------------------------------------------------------------------------------------

    @Test
    public void acquireRecordsOriginalHaDisablesItAndDrains() throws Exception {
        Hold hold = service.acquire(VM, VM_UUID, JOB);
        assertTrue(hold.isHeld());
        assertTrue(hold.originalHaEnabled);
        assertEquals(0, ha());
        assertTrue(service.isHeld(VM));
        assertEquals(Set.of(VM), service.heldAmong(List.of(VM, 8L)));
    }

    @Test
    public void initiallyDisabledHaStaysFalseThroughRollback() throws Exception {
        sql("UPDATE vm_instance SET ha_enabled=0");
        Hold hold = service.acquire(VM, VM_UUID, JOB);
        assertFalse(hold.originalHaEnabled);
        service.releaseAfterRollback(VM, VM_UUID, JOB, true, true);
        assertEquals(0, ha());
        assertFalse(service.isHeld(VM));
    }

    @Test
    public void originallyEnabledHaIsRestoredAsTheLastStepOfRollback() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        service.releaseAfterRollback(VM, VM_UUID, JOB, true, true);
        assertEquals(1, ha());
        assertNull(service.get(VM));
    }

    @Test
    public void lostReplyRetryIsIdempotentAndAnotherJobIsRefused() throws Exception {
        Hold first = service.acquire(VM, VM_UUID, JOB);
        Hold again = service.acquire(VM, VM_UUID, JOB); // the reply was lost: same call again
        assertEquals(first.jobUuid, again.jobUuid);
        assertTrue(again.originalHaEnabled); // not re-read as the disabled value
        try {
            service.acquire(VM, VM_UUID, JOB2);
            fail("another job took a held VM");
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("another migration job"));
        }
        assertEquals(1, scalar("SELECT COUNT(*) FROM external_vm_migration_holds"));
    }

    @Test
    public void wrongVmIsRefused() throws Exception {
        for (String uuid : new String[] {OTHER_UUID}) {
            try {
                service.acquire(VM, uuid, JOB);
                fail("wrong UUID accepted");
            } catch (CloudRuntimeException expected) {
                assertTrue(expected.getMessage().contains("identity mismatch"));
            }
        }
        sql("UPDATE vm_instance SET hypervisor_type='KVM'");
        try {
            service.acquire(VM, VM_UUID, JOB);
            fail("a KVM VM was held");
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("not an External user VM"));
        }
        assertFalse(service.isHeld(VM));
        assertEquals(1, ha()); // nothing was touched
    }

    @Test
    public void releaseNamesTheExactVmAndJob() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        for (String[] wrong : new String[][] {{OTHER_UUID, JOB}, {VM_UUID, JOB2}}) {
            try {
                service.releaseAfterRollback(VM, wrong[0], wrong[1], true, true);
                fail("released by the wrong owner");
            } catch (CloudRuntimeException expected) {
                assertTrue(expected.getMessage().contains("owner or VM identity mismatch"));
            }
        }
        assertTrue(service.isHeld(VM));
    }

    // ---- drain: competing writers ------------------------------------------------------------------------------

    private void staysDraining(String... setup) throws Exception {
        sql(setup);
        Hold hold = service.acquire(VM, VM_UUID, JOB);
        assertEquals("draining", hold.phase);
        // HA is already off and the hold already refuses new writers while the old ones finish.
        assertEquals(0, ha());
        assertTrue(service.isHeld(VM));
    }

    @Test
    public void competingAdminApiJobKeepsTheHoldDraining() throws Exception {
        staysDraining("INSERT INTO async_job (job_status,instance_type,instance_id) VALUES (0,'VirtualMachine'," + VM + ")");
        sql("UPDATE async_job SET job_status=1");
        assertTrue(service.acquire(VM, VM_UUID, JOB).isHeld());
    }

    @Test
    public void queuedVolumeJobOfTheVmKeepsTheHoldDraining() throws Exception {
        sql("INSERT INTO volumes (id,instance_id) VALUES (70," + VM + ")");
        staysDraining("INSERT INTO async_job (job_status,instance_type,instance_id) VALUES (0,'Volume',70)");
    }

    @Test
    public void queuedVmWorkJobKeepsTheHoldDraining() throws Exception {
        sql("INSERT INTO async_job (id,job_status,instance_type,instance_id) VALUES (900,0,'None',0)");
        staysDraining("INSERT INTO vm_work_job (id,vm_instance_id) VALUES (900," + VM + ")");
        sql("UPDATE async_job SET job_status=2");
        assertTrue(service.acquire(VM, VM_UUID, JOB).isHeld());
    }

    @Test
    public void orchestrationStepKeepsTheHoldDraining() throws Exception {
        staysDraining("INSERT INTO op_it_work (id,instance_id,step) VALUES ('w1'," + VM + ",'Starting')");
        sql("UPDATE op_it_work SET step='Done'");
        assertTrue(service.acquire(VM, VM_UUID, JOB).isHeld());
    }

    @Test
    public void haWorkItemKeepsTheHoldDraining() throws Exception {
        staysDraining("INSERT INTO op_ha_work (instance_id,step) VALUES (" + VM + ",'Scheduled')");
        sql("UPDATE op_ha_work SET step='Done'");
        assertTrue(service.acquire(VM, VM_UUID, JOB).isHeld());
    }

    @Test
    public void providerOperationLeaseKeepsTheHoldDraining() throws Exception {
        staysDraining("INSERT INTO external_adoption_claims (id,proxmox_cluster,proxmox_vmid,state,operation_lease_id,cloudstack_vm_ref) VALUES "
                + "('cccccccc-cccc-4ccc-8ccc-cccccccccccc','atclu01',41,'operating','dddddddd-dddd-4ddd-8ddd-dddddddddddd','" + VM_UUID + "')");
    }

    @Test
    public void runningExternalDiskChangeOrRefreshKeepsTheHoldDraining() throws Exception {
        service.lockBusy = true;
        assertEquals("draining", service.acquire(VM, VM_UUID, JOB).phase);
        service.lockBusy = false;
        assertTrue(service.acquire(VM, VM_UUID, JOB).isHeld());
    }

    @Test
    public void twoAdminsRacingExactlyOneWins() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<String> a = () -> attempt(JOB);
            Callable<String> b = () -> attempt(JOB2);
            Future<String> fa = pool.submit(a);
            Future<String> fb = pool.submit(b);
            String ra = fa.get();
            String rb = fb.get();
            assertEquals(1, (ra.equals("won") ? 1 : 0) + (rb.equals("won") ? 1 : 0));
            assertEquals(1, scalar("SELECT COUNT(*) FROM external_vm_migration_holds"));
            assertEquals(0, ha());
        } finally {
            pool.shutdownNow();
        }
    }

    private String attempt(String job) {
        try {
            service.acquire(VM, VM_UUID, job);
            return "won";
        } catch (CloudRuntimeException e) {
            return "lost";
        }
    }

    // ---- restart, crash, no auto release -------------------------------------------------------------------------

    @Test
    public void holdSurvivesRestartAndNothingExpiresIt() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        sql("UPDATE external_vm_migration_holds SET created_at='2000-01-01', updated_at='2000-01-01'");
        TestService restarted = new TestService(); // a new management server process
        restarted.applySchema();
        assertTrue(restarted.isHeld(VM));
        assertEquals("held", restarted.get(VM).phase);
        assertEquals(0, ha());
    }

    @Test
    public void crashBeforeCommitOfAcquireLeavesNothingAndHaUntouched() throws Exception {
        service.failNextCommit = true;
        try {
            service.acquire(VM, VM_UUID, JOB);
            fail();
        } catch (IllegalStateException expected) {
            // the process died between the writes and the commit
        }
        assertFalse(service.isHeld(VM));
        assertEquals(1, ha());
        assertTrue(service.acquire(VM, VM_UUID, JOB).isHeld()); // the retry works
    }

    // ---- release only by rollback or rehome ----------------------------------------------------------------------

    @Test
    public void rollbackNeedsTheTargetStoppedAndSourceVerified() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        for (boolean[] flags : new boolean[][] {{false, true}, {true, false}, {false, false}}) {
            try {
                service.releaseAfterRollback(VM, VM_UUID, JOB, flags[0], flags[1]);
                fail("released without the verification");
            } catch (CloudRuntimeException expected) {
                assertTrue(expected.getMessage().contains("target stopped"));
            }
        }
        assertTrue(service.isHeld(VM));
    }

    @Test
    public void rollbackRefusedWhenTheRecordMovedFromItsBinding() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        sql("UPDATE vm_instance SET host_id=200"); // something changed the placement while held
        try {
            service.releaseAfterRollback(VM, VM_UUID, JOB, true, true);
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("binding"));
        }
        assertTrue(service.isHeld(VM));
        assertEquals(0, ha());
    }

    @Test
    public void rollbackRefusedWhenProviderIdentityDetailsChanged() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        sql("UPDATE vm_instance_details SET value='99' WHERE name='External:proxmox_vmid'");
        try {
            service.releaseAfterRollback(VM, VM_UUID, JOB, true, true);
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("binding"));
        }
    }

    @Test
    public void releaseAfterRehomeNeedsTheRehomedPhase() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        try {
            service.releaseAfterRehome(VM, VM_UUID, JOB);
            fail("released before the rehome");
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("not rehomed"));
        }
        service.markRehomed(VM, VM_UUID, JOB, "{}");
        assertEquals("rehomed", service.get(VM).phase);
        service.releaseAfterRehome(VM, VM_UUID, JOB);
        assertEquals(1, ha());
        assertFalse(service.isHeld(VM));
    }

    @Test
    public void afterRehomeARollbackReleaseIsRefused() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        service.markRehomed(VM, VM_UUID, JOB, "{}");
        try {
            service.releaseAfterRollback(VM, VM_UUID, JOB, true, true);
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("rehomed"));
        }
        assertTrue(service.isHeld(VM));
    }

    @Test
    public void haRestoreIsACompareAndSetAndFailsClosed() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        service.markRehomed(VM, VM_UUID, JOB, "{}");
        sql("UPDATE vm_instance SET ha_enabled=1"); // someone re-enabled HA while held
        try {
            service.releaseAfterRehome(VM, VM_UUID, JOB);
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("held HA state changed"));
        }
        assertTrue(service.isHeld(VM));
    }

    @Test
    public void crashBeforeCommitOfReleaseKeepsHoldAndHeldHaValue() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        service.markRehomed(VM, VM_UUID, JOB, "{}");
        service.failNextCommit = true;
        try {
            service.releaseAfterRehome(VM, VM_UUID, JOB);
            fail();
        } catch (IllegalStateException expected) {
            // died before the commit
        }
        assertTrue(service.isHeld(VM));
        assertEquals(0, ha());
        service.releaseAfterRehome(VM, VM_UUID, JOB);
        assertEquals(1, ha());
    }

    @Test
    public void crashMidRehomeRollsBackTheRehomedMarkAndTheHoldStaysHeld() throws Exception {
        service.acquire(VM, VM_UUID, JOB);
        service.failNextCommit = true;
        try {
            service.markRehomed(VM, VM_UUID, JOB, "{\"x\":1}");
            fail();
        } catch (IllegalStateException expected) {
            // the rehome transaction died
        }
        Hold hold = service.get(VM);
        assertEquals("held", hold.phase);
        assertNull(service.rehomeJson(VM));
        service.lockHeldForRehome(VM, VM_UUID, JOB); // a retry may rehome again
    }

    @Test
    public void rehomeRefusedWhileDrainingOrWhenTheRecordChanged() throws Exception {
        sql("INSERT INTO op_ha_work (instance_id,step) VALUES (" + VM + ",'Scheduled')");
        service.acquire(VM, VM_UUID, JOB);
        try {
            service.lockHeldForRehome(VM, VM_UUID, JOB);
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("draining"));
        }
        sql("UPDATE op_ha_work SET step='Done'");
        service.acquire(VM, VM_UUID, JOB);
        sql("UPDATE vm_instance SET last_host_id=5");
        try {
            service.lockHeldForRehome(VM, VM_UUID, JOB);
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("changed while held"));
        }
    }

    // ---- unmanaged source guard ----------------------------------------------------------------------------------

    @Test
    public void guardRefusesAnIdentityCloudStackAlreadyOwns() throws Exception {
        try {
            service.guardUnmanagedSource(JOB, "atclu01", "41");
            fail("an owned VM was guarded as unmanaged");
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("already owns"));
        }
        service.guardUnmanagedSource(JOB, "atclu01", "77");
        service.guardUnmanagedSource(JOB, "atclu01", "77"); // idempotent for the same job
        assertTrue(service.isSourceGuarded("atclu01", "77"));
        try {
            service.guardUnmanagedSource(JOB2, "atclu01", "77");
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(expected.getMessage().contains("another migration job"));
        }
        try {
            service.releaseSourceGuard(JOB2, "atclu01", "77");
            fail();
        } catch (CloudRuntimeException expected) {
            assertTrue(service.isSourceGuarded("atclu01", "77"));
        }
        service.releaseSourceGuard(JOB, "atclu01", "77");
        assertFalse(service.isSourceGuarded("atclu01", "77"));
    }

    @Test
    public void guardAlsoSeesAClaimRow() throws Exception {
        sql("INSERT INTO external_adoption_claims (id,proxmox_cluster,proxmox_vmid,state) VALUES ('eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee','pve1',300,'bound')");
        try {
            service.guardUnmanagedSource(JOB, "pve1", "300");
            fail();
        } catch (CloudRuntimeException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
