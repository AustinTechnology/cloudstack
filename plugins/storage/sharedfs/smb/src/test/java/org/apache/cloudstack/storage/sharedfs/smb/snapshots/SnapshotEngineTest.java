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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.storage.sharedfs.smb.core.AgentPayload;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAlerts;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.JobStore;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.utils.exception.CloudRuntimeException;

public class SnapshotEngineTest {
    private static final long VM = 77L;
    private static final Instant NOW = Instant.parse("2026-12-02T03:04:05Z");

    private SnapshotEngine engine;
    private SnapshotStore store;
    private FileServerAgent agent;
    private HistoryStore history;
    private FileSharesAlerts alerts;
    private FileServer server;
    private final List<AgentPayload> sent = new ArrayList<>();
    private String createOutput = "{\"token\":\"x\",\"shares\":[\"finance\",\"hr\"]}";

    @Before
    public void setUp() throws Exception {
        engine = new SnapshotEngine();
        store = mock(SnapshotStore.class);
        agent = mock(FileServerAgent.class);
        history = mock(HistoryStore.class);
        alerts = mock(FileSharesAlerts.class);
        ReflectionTestUtils.setField(engine, "store", store);
        ReflectionTestUtils.setField(engine, "agent", agent);
        ReflectionTestUtils.setField(engine, "history", history);
        ReflectionTestUtils.setField(engine, "alerts", alerts);
        server = new FileServer();
        server.id = 5;
        server.uuid = "srv-uuid";
        server.hostname = "FS01";
        server.flavor = "samba";
        FileServerFlavor flavor = mock(FileServerFlavor.class);
        when(agent.requireFlavor(server)).thenReturn(flavor);
        // run the job body like the real agent does, and answer commands by their sub-command
        doAnswer(inv -> {
            FileServerAgent.JobBody body = inv.getArgument(5);
            return body.run(new JobStore.Job());
        }).when(agent).run(anyLong(), anyString(), anyString(), any(), any(), any());
        when(agent.execute(anyLong(), any(AgentPayload.class))).thenAnswer(inv -> {
            AgentPayload p = inv.getArgument(1);
            sent.add(p);
            String sub = p.argv.get(2);
            return "create".equals(sub) ? createOutput : "{}";
        });
        when(store.insert(anyLong(), anyString(), anyString(), any(), any())).thenAnswer(inv -> {
            FileSnapshot s = new FileSnapshot();
            s.id = 100;
            s.uuid = "snap-uuid";
            s.serverId = inv.getArgument(0);
            s.token = inv.getArgument(1);
            s.kind = inv.getArgument(2);
            s.userId = inv.getArgument(4);
            s.state = FileSnapshot.CREATING;
            return s;
        });
    }

    private static FileSnapshot ready(long id, String token, String kind) {
        FileSnapshot s = new FileSnapshot();
        s.id = id;
        s.uuid = "u" + id;
        s.serverId = 5;
        s.token = token;
        s.kind = kind;
        s.state = FileSnapshot.READY;
        return s;
    }

    @Test
    public void aManualSnapshotRunsTheAgentCommandWithTheGmtTokenAndEndsReady() throws Exception {
        FileSnapshot s = engine.create(server, VM, FileSnapshot.MANUAL, "before the migration", 9L, NOW);
        assertEquals("@GMT-2026.12.02-03.04.05", s.token);
        assertEquals(FileSnapshot.READY, s.state);
        assertEquals(List.of(AgentCliSnapshotCommands.AGENT, "snapshot", "create", "--token", "@GMT-2026.12.02-03.04.05"), sent.get(0).argv);
        verify(agent).waitForGuestAgent(VM);
        verify(store).setState(100, FileSnapshot.READY);
        verify(store).clearFailed(5);
        verify(history).record(eq(5L), any(), eq("SNAPSHOT.CREATE"), anyString(), eq(9L));
        verify(store).insert(5, "@GMT-2026.12.02-03.04.05", FileSnapshot.MANUAL, "before the migration", 9L);
    }

    @Test
    public void aScheduledSnapshotPingsOnceInsteadOfWaitingForTheGuestAgent() throws Exception {
        engine.create(server, VM, FileSnapshot.SCHEDULED, null, null, NOW);
        verify(agent).requireGuestAgent(VM);
        verify(agent, org.mockito.Mockito.never()).waitForGuestAgent(VM);
    }

    @Test
    public void aServerWithoutSharesGetsNoScheduledSnapshotAndRefusesAManualOne() {
        createOutput = "{\"token\":\"x\",\"shares\":[]}";
        assertNull(engine.create(server, VM, FileSnapshot.SCHEDULED, null, null, NOW));
        verify(store).remove(100);
        CloudRuntimeException e = assertThrows(CloudRuntimeException.class, () -> engine.create(server, VM, FileSnapshot.MANUAL, null, 9L, NOW));
        assertTrue(e.getMessage(), e.getMessage().contains("no shares"));
    }

    @Test
    public void aFailedManualSnapshotLeavesNoRowAndSaysSo() throws Exception {
        when(agent.execute(anyLong(), any(AgentPayload.class))).thenThrow(new GuestAgentChannel.GuestAgentException("btrfs: no space left"));
        doAnswer(inv -> {
            FileServerAgent.JobBody body = inv.getArgument(5);
            try {
                return body.run(new JobStore.Job());
            } catch (GuestAgentChannel.GuestAgentException e) {
                throw new CloudRuntimeException("File server job snapshot-create failed: " + e.getMessage(), e);
            }
        }).when(agent).run(anyLong(), anyString(), anyString(), any(), any(), any());
        assertThrows(CloudRuntimeException.class, () -> engine.create(server, VM, FileSnapshot.MANUAL, null, 9L, NOW));
        verify(store).setState(100, FileSnapshot.FAILED);
        verify(store).remove(100);
        verify(history).record(eq(5L), any(), eq("SNAPSHOT.FAILED"), anyString(), eq(9L));
        verify(alerts, never()).raiseOnTransition(anyString(), any(), anyString(), anyString());
    }

    @Test
    public void scheduledFailuresAlertFromTheSecondOneInARowAndRecoveryReportsOk() throws Exception {
        doAnswer(inv -> {
            throw new CloudRuntimeException("File server job snapshot-create timed out");
        }).when(agent).run(anyLong(), anyString(), anyString(), any(), any(), any());
        when(store.consecutiveScheduledFailures(5)).thenReturn(1L, 2L);
        SnapshotPolicy p = SnapshotPolicy.defaults();
        engine.runScheduled(server, VM, p, 60, NOW);
        engine.runScheduled(server, VM, p, 60, NOW.plusSeconds(3600));
        ArgumentCaptor<FileSharesAlerts.State> states = ArgumentCaptor.forClass(FileSharesAlerts.State.class);
        verify(alerts, times(2)).raiseOnTransition(eq("snapshot:srv-uuid"), states.capture(), anyString(), anyString());
        assertEquals(List.of(FileSharesAlerts.State.OK, FileSharesAlerts.State.PROBLEM), states.getAllValues());
        verify(store, never()).remove(anyLong());
    }

    @Test
    public void aScheduledRunPrunesAfterItsSnapshot() {
        when(store.readyScheduled(5)).thenReturn(List.of(ready(1, "@GMT-2026.11.01-00.00.00", FileSnapshot.SCHEDULED), ready(2, "@GMT-2026.12.02-01.00.00", FileSnapshot.SCHEDULED)));
        when(store.deleting(5)).thenReturn(new ArrayList<>());
        SnapshotPolicy p = SnapshotPolicy.merge(SnapshotPolicy.defaults(), null, null, null, null, 1, 0, 0, 60);
        engine.runScheduled(server, VM, p, 60, NOW);
        verify(store).remove(1);
        verify(store, never()).remove(2);
        assertEquals("delete", sent.get(sent.size() - 1).argv.get(2));
        assertEquals("@GMT-2026.11.01-00.00.00", sent.get(sent.size() - 1).argv.get(4));
    }

    @Test
    public void pruneNeverSelectsManualSnapshotsAndRetriesHalfDeletedOnes() {
        FileSnapshot half = ready(3, "@GMT-2026.10.01-00.00.00", FileSnapshot.MANUAL);
        half.state = FileSnapshot.DELETING;
        when(store.readyScheduled(5)).thenReturn(List.of(ready(2, "@GMT-2026.12.02-01.00.00", FileSnapshot.SCHEDULED)));
        when(store.deleting(5)).thenReturn(List.of(half));
        SnapshotPolicy p = SnapshotPolicy.merge(SnapshotPolicy.defaults(), null, null, null, null, 5, 0, 0, 60);
        assertEquals(1, engine.prune(server, VM, p, 60, null));
        verify(store).remove(3);
        verify(store, never()).remove(2);
    }

    @Test
    public void aFailedDeleteInAPruneKeepsTheRowDeletingAndTheOthersGoOn() throws Exception {
        when(store.readyScheduled(5)).thenReturn(List.of(ready(1, "@GMT-2026.10.01-00.00.00", FileSnapshot.SCHEDULED), ready(2, "@GMT-2026.10.02-00.00.00", FileSnapshot.SCHEDULED),
                ready(9, "@GMT-2026.12.02-01.00.00", FileSnapshot.SCHEDULED)));
        when(store.deleting(5)).thenReturn(new ArrayList<>());
        when(agent.execute(anyLong(), any(AgentPayload.class))).thenAnswer(inv -> {
            AgentPayload p = inv.getArgument(1);
            if (p.argv.contains("@GMT-2026.10.01-00.00.00")) {
                throw new GuestAgentChannel.GuestAgentException("device busy");
            }
            return "{}";
        });
        doAnswer(inv -> {
            FileServerAgent.JobBody body = inv.getArgument(5);
            try {
                return body.run(new JobStore.Job());
            } catch (GuestAgentChannel.GuestAgentException e) {
                throw new CloudRuntimeException(e.getMessage());
            }
        }).when(agent).run(anyLong(), anyString(), anyString(), any(), any(), any());
        SnapshotPolicy p = SnapshotPolicy.merge(SnapshotPolicy.defaults(), null, null, null, null, 1, 0, 0, 60);
        assertThrows(CloudRuntimeException.class, () -> engine.prune(server, VM, p, 60, null));
        verify(store).remove(2);
        verify(store, never()).remove(1);
        verify(history).record(eq(5L), any(), eq("SNAPSHOT.PRUNE.FAILED"), anyString(), any());
    }

    @Test
    public void deleteMarksDeletingRunsTheAgentThenRemovesTheRow() {
        engine.delete(server, VM, ready(4, "@GMT-2026.12.01-00.00.00", FileSnapshot.MANUAL), 9L);
        verify(store).setState(4, FileSnapshot.DELETING);
        verify(store).remove(4);
        assertEquals(List.of(AgentCliSnapshotCommands.AGENT, "snapshot", "delete", "--token", "@GMT-2026.12.01-00.00.00"), sent.get(0).argv);
    }

    @Test
    public void thePerVolumeLimitRefusesANewSnapshotBeforeAnythingIsWritten() {
        when(store.countLive(5)).thenReturn((long) SnapshotEngine.MAX_LIVE);
        assertThrows(CloudRuntimeException.class, () -> engine.create(server, VM, FileSnapshot.MANUAL, null, 9L, NOW));
        verify(store, never()).insert(anyLong(), anyString(), anyString(), any(), any());
    }

    @Test
    public void restoreCopiesIntoANewTimestampedFolderInThePolicyZone() {
        SnapshotStore.ShareRef share = new SnapshotStore.ShareRef();
        share.id = 8;
        share.name = "finance";
        FileSnapshot snap = ready(4, "@GMT-2026.12.01-00.00.00", FileSnapshot.SCHEDULED);
        SnapshotEngine.Restored r = engine.restore(server, VM, share, snap, "Reports/2026", ZoneId.of("Australia/Perth"), 9L, NOW);
        assertEquals("Restored-20261202-110405", r.folder);
        assertEquals(List.of(AgentCliSnapshotCommands.AGENT, "snapshot", "restore", "--share", "finance", "--token", "@GMT-2026.12.01-00.00.00", "--dest", "Restored-20261202-110405",
                "--path", "Reports/2026"), sent.get(0).argv);
        verify(history).record(eq(5L), eq(8L), eq("SNAPSHOT.RESTORE"), anyString(), eq(9L));
        verify(store, never()).remove(anyLong());
        engine.restore(server, VM, share, snap, null, ZoneId.of("UTC"), 9L, NOW);
        assertEquals(9, sent.get(1).argv.size());
    }

    @Test
    public void aFlavourThatBringsItsOwnCommandsIsUsed() {
        class Own implements FileServerFlavor, SnapshotCommands {
            public String name() {
                return "own";
            }

            public org.apache.cloudstack.storage.sharedfs.SharedFS.FileSystemType fsType() {
                return null;
            }

            public int minCpu() {
                return 1;
            }

            public long minRamMb() {
                return 1;
            }

            public AgentPayload bootstrap(FileServer s) {
                return null;
            }

            public AgentPayload render(org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState d) {
                return null;
            }

            public AgentPayload join(FileServer s, org.apache.cloudstack.storage.sharedfs.smb.core.JoinRequest r) {
                return null;
            }

            public AgentPayload status(FileServer s) {
                return null;
            }

            public org.apache.cloudstack.storage.sharedfs.smb.core.AgentStatus parseStatus(String json) {
                return null;
            }

            public AgentPayload create(String token) {
                return new AgentPayload().command(5, "vss", "create");
            }

            public AgentPayload delete(String token) {
                return new AgentPayload().command(5, "vss", "delete");
            }

            public AgentPayload restore(String share, String token, String path, String dest, int timeout) {
                return new AgentPayload().command(5, "vss", "restore");
            }
        }
        Own own = new Own();
        when(agent.requireFlavor(server)).thenReturn(own);
        assertEquals("vss", engine.commands(server).create("t").argv.get(0));
    }

    @Test
    public void pathsAreNormalisedAndTraversalIsRefused() {
        assertNull(SnapshotEngine.normalisePath(null));
        assertNull(SnapshotEngine.normalisePath("  "));
        assertNull(SnapshotEngine.normalisePath("\\/"));
        assertEquals("Finance/2026", SnapshotEngine.normalisePath("\\Finance\\2026\\"));
        assertEquals("a/b", SnapshotEngine.normalisePath("/a//b/"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotEngine.normalisePath("../etc"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotEngine.normalisePath("a/./b"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotEngine.normalisePath("a\\..\\b"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotEngine.normalisePath("a\u0000b"));
        assertThrows(IllegalArgumentException.class, () -> SnapshotEngine.normalisePath("x".repeat(1025)));
    }
}
