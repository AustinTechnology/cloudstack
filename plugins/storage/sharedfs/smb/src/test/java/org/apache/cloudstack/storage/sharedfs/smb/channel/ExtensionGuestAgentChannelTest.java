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
package org.apache.cloudstack.storage.sharedfs.smb.channel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.framework.extensions.manager.ExtensionsManager;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel.GuestAgentException;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel.GuestAgentTimeoutException;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import com.cloud.agent.api.Answer;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.dao.VMInstanceDao;

public class ExtensionGuestAgentChannelTest {
    private static final long VM = 42L;
    private static final String SECRET = "Sup3r-S3cret-Passw0rd";

    private ExtensionsManager extensions;
    private ExtensionGuestAgentChannel channel;
    private VMInstanceVO vm;

    @Before
    public void setUp() {
        extensions = mock(ExtensionsManager.class);
        VMInstanceDao dao = mock(VMInstanceDao.class);
        vm = mock(VMInstanceVO.class);
        when(dao.findById(VM)).thenReturn(vm);
        channel = new ExtensionGuestAgentChannel(extensions, dao);
    }

    private static Answer answer(boolean ok, String details) {
        return new Answer(null, ok, details);
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<Map<String, Object>> captureCalls(String action, int unused, Answer... answers) {
        ArgumentCaptor<Map<String, Object>> c = ArgumentCaptor.forClass(Map.class);
        org.mockito.stubbing.OngoingStubbing<Answer> s = when(extensions.runInstanceGuestAction(eq(vm), eq(action), c.capture(), anyInt()));
        for (Answer a : answers) {
            s = s.thenReturn(a);
        }
        return c;
    }

    // ---- ping

    @Test
    public void pingIsTrueOnlyWhenTheAgentIsReachable() {
        when(extensions.runInstanceGuestAction(eq(vm), eq("guestping"), anyMap(), anyInt()))
                .thenReturn(answer(true, "{\"status\":\"success\",\"reachable\":true,\"power\":\"running\"}"))
                .thenReturn(answer(true, "{\"status\":\"success\",\"reachable\":false,\"power\":\"stopped\"}"))
                .thenReturn(answer(false, "The instance's extension does not support the guest agent."))
                .thenThrow(new IllegalStateException("boom"));
        assertTrue(channel.ping(VM));
        assertFalse(channel.ping(VM));
        assertFalse(channel.ping(VM));
        assertFalse(channel.ping(VM));
    }

    @Test
    public void pingOfAnUnknownVmIsFalseAndSendsNothing() {
        assertFalse(channel.ping(7L));
        verify(extensions, never()).runInstanceGuestAction(any(), anyString(), anyMap(), anyInt());
    }

    // ---- writeFile

    @Test
    public void writeFileSendsPathAndBase64Content() throws Exception {
        ArgumentCaptor<Map<String, Object>> c = captureCalls("guestfilewrite", 1, answer(true, "{\"status\":\"success\",\"bytes\":5}"));
        channel.writeFile(VM, "/etc/samba/x.conf", "hello".getBytes(StandardCharsets.UTF_8), null);
        assertEquals("/etc/samba/x.conf", c.getValue().get("path"));
        assertEquals(Base64.getEncoder().encodeToString("hello".getBytes(StandardCharsets.UTF_8)), c.getValue().get("content"));
        assertFalse(c.getValue().containsKey("mode"));
        verify(extensions, never()).runInstanceGuestAction(any(), eq("guestexec"), anyMap(), anyInt());
    }

    @Test
    public void aSecretFileGoesIntoAPrivateDirectoryAndIsNarrowedByTheExtension() throws Exception {
        ArgumentCaptor<Map<String, Object>> exec = captureCalls("guestexec", 1, answer(true, "{\"status\":\"success\",\"exited\":true,\"exitcode\":0}"));
        ArgumentCaptor<Map<String, Object>> write = captureCalls("guestfilewrite", 1, answer(true, "{\"status\":\"success\",\"bytes\":" + SECRET.length() + "}"));
        channel.writeFile(VM, "/run/fileshares/join.secret", SECRET.getBytes(StandardCharsets.UTF_8), "0600");
        assertEquals(List.of("mkdir", "-p", "-m", "0700", "--", "/run/fileshares"), exec.getValue().get("argv"));
        assertEquals("0600", write.getValue().get("mode"));
        assertFalse("the secret must not be in an argument list", exec.getValue().toString().contains(SECRET));
        assertFalse(exec.getValue().toString().contains(Base64.getEncoder().encodeToString(SECRET.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    public void writeFileRefusesWhatTheExtensionWouldRefuseWithoutSendingIt() {
        byte[] big = new byte[ExtensionGuestAgentChannel.MAX_BYTES + 1];
        for (String path : new String[] {"relative/x", "/a/../etc/x", "/a\nb", "/" + "x".repeat(1100)}) {
            try {
                channel.writeFile(VM, path, "x".getBytes(StandardCharsets.UTF_8), null);
                fail(path);
            } catch (GuestAgentException expected) {
                // fine
            }
        }
        try {
            channel.writeFile(VM, "/x", big, null);
            fail();
        } catch (GuestAgentException e) {
            assertTrue(e.getMessage().contains(String.valueOf(ExtensionGuestAgentChannel.MAX_BYTES)));
        }
        try {
            channel.writeFile(VM, "/x", "x".getBytes(StandardCharsets.UTF_8), "rw-");
            fail();
        } catch (GuestAgentException expected) {
            // fine
        }
        verify(extensions, never()).runInstanceGuestAction(any(), anyString(), anyMap(), anyInt());
    }

    @Test
    public void writeFileAtTheCapIsSent() throws Exception {
        captureCalls("guestfilewrite", 1, answer(true, "{\"status\":\"success\",\"bytes\":" + ExtensionGuestAgentChannel.MAX_BYTES + "}"));
        channel.writeFile(VM, "C:\\ProgramData\\x.json", new byte[ExtensionGuestAgentChannel.MAX_BYTES], null);
    }

    @Test
    public void writeFileFailureCarriesTheExtensionReasonButNeverTheContent() {
        when(extensions.runInstanceGuestAction(eq(vm), eq("guestfilewrite"), anyMap(), anyInt()))
                .thenReturn(answer(false, "{\"status\":\"error\",\"error\":\"Guest agent file-write failed (is the agent running?)\"}"));
        try {
            channel.writeFile(VM, "/etc/x", SECRET.getBytes(StandardCharsets.UTF_8), null);
            fail();
        } catch (GuestAgentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("file-write failed"));
            assertFalse(e.getMessage().contains(SECRET));
        }
    }

    @Test
    public void aShortWriteIsAnError() {
        captureCalls("guestfilewrite", 1, answer(true, "{\"status\":\"success\",\"bytes\":3}"));
        try {
            channel.writeFile(VM, "/etc/x", "hello".getBytes(StandardCharsets.UTF_8), null);
            fail();
        } catch (GuestAgentException e) {
            assertTrue(e.getMessage().contains("3 of 5"));
        }
    }

    // ---- exec

    @Test
    public void execReturnsExitCodeAndOutputAndAnonZeroExitIsNotAnError() throws Exception {
        ArgumentCaptor<Map<String, Object>> c = captureCalls("guestexec", 1,
                answer(true, "{\"status\":\"success\",\"pid\":11,\"exited\":true,\"exitcode\":3,\"stdout\":\"out\",\"stderr\":\"err\"}"));
        GuestAgentChannel.ExecResult r = channel.exec(VM, List.of("smbstatus", "-j"), null, 30);
        assertEquals(3, r.exitCode);
        assertEquals("out", r.stdout);
        assertEquals("err", r.stderr);
        assertEquals(List.of("smbstatus", "-j"), c.getValue().get("argv"));
        assertEquals(30, c.getValue().get("timeout"));
        assertFalse(c.getValue().containsKey("stdin"));
    }

    @Test
    public void execPassesStdinOnlyAsTheBase64Parameter() throws Exception {
        ArgumentCaptor<Map<String, Object>> c = captureCalls("guestexec", 1, answer(true, "{\"status\":\"success\",\"exited\":true,\"exitcode\":0}"));
        GuestAgentChannel.ExecResult r = channel.exec(VM, List.of("net", "ads", "join", "-U", "svc"), SECRET, 120);
        assertEquals(Base64.getEncoder().encodeToString(SECRET.getBytes(StandardCharsets.UTF_8)), c.getValue().get("stdin"));
        assertFalse(c.getValue().get("argv").toString().contains(SECRET));
        assertEquals("", r.stdout);
    }

    @Test
    public void execOfASignalledProcessReportsTheShellConvention() throws Exception {
        captureCalls("guestexec", 1, answer(true, "{\"status\":\"success\",\"exited\":true,\"signal\":9}"));
        assertEquals(137, channel.exec(VM, List.of("x"), null, 5).exitCode);
    }

    @Test
    public void aLongTimeoutResumesTheSameProcessByPid() throws Exception {
        String running = "{\"status\":\"error\",\"error\":\"The process was still running when the timeout passed\",\"pid\":77,\"exited\":false,\"timed_out\":true}";
        ArgumentCaptor<Map<String, Object>> c = captureCalls("guestexec", 3, answer(false, running), answer(false, running),
                answer(true, "{\"status\":\"success\",\"pid\":77,\"exited\":true,\"exitcode\":0,\"stdout\":\"joined\"}"));
        GuestAgentChannel.ExecResult r = channel.exec(VM, List.of("join"), SECRET, 1500);
        assertEquals("joined", r.stdout);
        List<Map<String, Object>> calls = c.getAllValues();
        assertEquals(3, calls.size());
        assertEquals(600, calls.get(0).get("timeout"));
        assertTrue(calls.get(0).containsKey("argv"));
        for (int i = 1; i < 3; i++) {
            assertEquals("77", calls.get(i).get("pid"));
            assertFalse("the command and the secret are sent once", calls.get(i).containsKey("argv") || calls.get(i).containsKey("stdin"));
        }
        assertTrue((Integer) calls.get(2).get("timeout") <= 600);
    }

    @Test
    public void aProcessStillRunningAtTheEndOfTheTimeoutIsATimeout() {
        String running = "{\"status\":\"error\",\"error\":\"still running\",\"pid\":77,\"exited\":false,\"timed_out\":true}";
        captureCalls("guestexec", 1, answer(false, running));
        try {
            channel.exec(VM, List.of("sleep", "9"), null, 1);
            fail();
        } catch (GuestAgentTimeoutException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("77"));
        } catch (GuestAgentException e) {
            fail("expected the timeout subtype: " + e);
        }
    }

    @Test
    public void execErrorsAreClearAndPayloadFree() {
        captureCalls("guestexec", 1, answer(false, "{\"status\":\"error\",\"error\":\"The instance is not running; the guest agent is unavailable\"}"));
        try {
            channel.exec(VM, List.of("x"), SECRET, 5);
            fail();
        } catch (GuestAgentException e) {
            assertTrue(e.getMessage().contains("not running"));
            assertFalse(e.getMessage().contains(SECRET));
        }
    }

    @Test
    public void aTransportFailureIsWrappedAndAnUnparsableAnswerIsClipped() {
        when(extensions.runInstanceGuestAction(eq(vm), eq("guestexec"), anyMap(), anyInt()))
                .thenThrow(new IllegalStateException("agent gone"))
                .thenReturn(answer(false, "x".repeat(5000)))
                .thenReturn(null);
        for (int i = 0; i < 3; i++) {
            try {
                channel.exec(VM, List.of("x"), null, 5);
                fail();
            } catch (GuestAgentException e) {
                assertTrue(e.getMessage(), e.getMessage().length() < 400);
            }
        }
    }

    @Test
    public void execRefusesWhatCannotBeSent() {
        for (Object[] a : new Object[][] {{List.of(), null, 5}, {List.of("x"), null, 0}, {List.of("x"), "a\0b", 5}, {List.of("x"), "x".repeat(ExtensionGuestAgentChannel.MAX_BYTES + 1), 5}}) {
            try {
                channel.exec(VM, (List<String>) a[0], (String) a[1], (Integer) a[2]);
                fail();
            } catch (GuestAgentException expected) {
                // fine
            }
        }
        verify(extensions, never()).runInstanceGuestAction(any(), anyString(), anyMap(), anyInt());
    }

    @Test
    public void theCallWaitCoversTheProcessTimeoutPlusAMargin() throws Exception {
        when(extensions.runInstanceGuestAction(eq(vm), eq("guestexec"), anyMap(), eq(30 + ExtensionGuestAgentChannel.CALL_MARGIN_SECONDS)))
                .thenReturn(answer(true, "{\"status\":\"success\",\"exited\":true,\"exitcode\":0}"));
        assertEquals(0, channel.exec(VM, List.of("x"), null, 30).exitCode);
    }
}
