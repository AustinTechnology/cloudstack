//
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
//
package org.apache.cloudstack.hypervisor.external.provisioner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.extension.Extension;
import org.apache.cloudstack.extension.ExtensionHelper;
import org.apache.cloudstack.framework.extensions.manager.ExtensionsManager;
import org.apache.cloudstack.hypervisor.external.adoption.AdoptionRegistry;
import org.apache.logging.log4j.Logger;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.agent.api.Answer;
import com.cloud.agent.api.PlugNicAnswer;
import com.cloud.agent.api.PlugNicCommand;
import com.cloud.agent.api.UnPlugNicAnswer;
import com.cloud.agent.api.UnPlugNicCommand;
import com.cloud.agent.api.to.NicTO;

import com.cloud.agent.api.CheckVirtualMachineAnswer;
import com.cloud.agent.api.CheckVirtualMachineCommand;
import com.cloud.agent.api.GetExternalConsoleAnswer;
import com.cloud.agent.api.GetExternalConsoleCommand;
import com.cloud.agent.api.GetVmIpAddressCommand;
import com.cloud.agent.api.HostVmStateReportEntry;
import com.cloud.agent.api.PrepareExternalProvisioningAnswer;
import com.cloud.agent.api.PrepareExternalProvisioningCommand;
import com.cloud.agent.api.RebootAnswer;
import com.cloud.agent.api.RebootCommand;
import com.cloud.agent.api.RunCustomActionAnswer;
import com.cloud.agent.api.RunCustomActionCommand;
import com.cloud.agent.api.StartAnswer;
import com.cloud.agent.api.StartCommand;
import com.cloud.agent.api.StopAnswer;
import com.cloud.agent.api.StopCommand;
import com.cloud.agent.api.to.VirtualMachineTO;
import com.cloud.host.Host;
import com.cloud.host.HostVO;
import com.cloud.host.dao.HostDao;
import com.cloud.hypervisor.Hypervisor;
import com.cloud.hypervisor.HypervisorGuru;
import com.cloud.hypervisor.HypervisorGuruManager;
import com.cloud.template.VirtualMachineTemplate;
import com.cloud.utils.FileUtil;
import com.cloud.utils.Pair;
import com.cloud.utils.PropertiesUtil;
import com.cloud.utils.script.Script;
import com.cloud.vm.UserVmVO;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.VirtualMachineProfile;
import com.cloud.vm.VmDetailConstants;
import com.cloud.vm.dao.UserVmDao;
import com.cloud.vm.dao.VMInstanceDao;

@RunWith(MockitoJUnitRunner.class)
public class ExternalPathPayloadProvisionerTest {

    @Test
    public void metricsCapabilityGateAvoidsExtensionDispatch() {
        HostVO host = mock(HostVO.class);
        when(hostDao.findByGuid("guid")).thenReturn(host);
        when(extensionsManager.getExternalAccessDetails(host, null)).thenReturn(Map.of("extension", Map.of()));
        assertNull(provisioner.getMetrics("guid", "ext", "relative", true));
        assertNull(provisioner.getMetrics("guid", "ext", "relative", false));
        verify(provisioner, never()).executeExternalCommand(any(), any(), anyMap(), anyInt(), any(), any());
    }

    @Test
    public void vmMetricsUseOneHostBatchAndNativeBindings() {
        HostVO host = mock(HostVO.class);
        when(hostDao.findByGuid("guid")).thenReturn(host);
        Map<String, Map<String, String>> details = new HashMap<>();
        details.put("host", new HashMap<>(Map.of("native_adoption_status", "true", "proxmox_cluster", "lab")));
        details.put("extension", new HashMap<>(Map.of("instancestatssupported", "true")));
        when(extensionsManager.getExternalAccessDetails(host, null)).thenReturn(details);
        doReturn("/checked").when(provisioner).getExtensionCheckedPath("ext", "relative");
        doReturn(Map.of("101", new AdoptionRegistry.StatusBinding("i-1-VM", "guest", "hash", "managed")))
                .when(provisioner).nativeStatusBindings("lab");
        doReturn(new Pair<>(true, "{\"status\":\"success\",\"timestamp\":1,\"vms\":{}}"))
                .when(provisioner).executeExternalCommand(eq("ext"), eq("vmstats"), anyMap(), eq(60), anyString(), eq("/checked"));
        assertNotNull(provisioner.getMetrics("guid", "ext", "relative", true));
        org.mockito.ArgumentCaptor<Map> payload = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(provisioner).executeExternalCommand(eq("ext"), eq("vmstats"), payload.capture(), eq(60), anyString(), eq("/checked"));
        assertEquals(Map.of("101", Map.of("cloudstack_instance_name", "i-1-VM", "expected_proxmox_name", "guest")),
                payload.getValue().get("native_adoption_status_bindings"));
        assertEquals(details, payload.getValue().get("externaldetails"));
    }

    @Test
    public void nativeStatusMapIsRegistryAuthoredAndExplicitlyOptedIn() {
        Map<String, Map<String, String>> details = new HashMap<>();
        details.put("host", new HashMap<>(Map.of("proxmox_cluster", "lab", "native_adoption_status", "true")));
        Map<String, Object> payload = new HashMap<>();
        payload.put("native_adoption_status_bindings", "untrusted");
        doReturn(Map.of("101", new AdoptionRegistry.StatusBinding("i-1-VM", "guest", "hash", "managed")))
                .when(provisioner).nativeStatusBindings("lab");
        provisioner.addNativeStatusBindings(details, payload);
        assertEquals(Map.of("101", Map.of("cloudstack_instance_name", "i-1-VM", "expected_proxmox_name", "guest")),
                payload.get("native_adoption_status_bindings"));
    }

    @Test
    public void inconsistentClaimIsReportedUnknownAndRetiredClaimIsReleasedOnceTheInstanceIsGone() {
        Map<String, Map<String, String>> details = new HashMap<>();
        details.put("host", new HashMap<>(Map.of("proxmox_cluster", "lab", "native_adoption_status", "true")));
        Map<String, Object> payload = new HashMap<>();
        AdoptionRegistry.Identity gone = new AdoptionRegistry.Identity("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", 1, "lab", 103,
                "0000000000000000000000000000000000000000000000000000000000000000", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "i-3-VM");
        Map<String, AdoptionRegistry.StatusBinding> bindings = new java.util.LinkedHashMap<>();
        bindings.put("101", new AdoptionRegistry.StatusBinding("i-1-VM", "guest", "hash", "managed"));
        bindings.put("102", new AdoptionRegistry.StatusBinding("i-2-VM", null, null, AdoptionRegistry.StatusBinding.INCONSISTENT));
        bindings.put("103", new AdoptionRegistry.StatusBinding("i-3-VM", "old", "hash", "retiring", gone));
        doReturn(bindings).when(provisioner).nativeStatusBindings("lab");
        doReturn(true).when(provisioner).releaseRetiredClaim(gone);
        assertEquals(java.util.List.of("i-2-VM"), provisioner.addNativeStatusBindings(details, payload));
        assertEquals(Map.of("101", Map.of("cloudstack_instance_name", "i-1-VM", "expected_proxmox_name", "guest")),
                payload.get("native_adoption_status_bindings"));
        // While the instance row still exists the retiring claim keeps its binding.
        doReturn(false).when(provisioner).releaseRetiredClaim(gone);
        provisioner.addNativeStatusBindings(details, payload);
        assertEquals(2, ((Map<?, ?>) payload.get("native_adoption_status_bindings")).size());
    }

    @Test
    public void nativeStatusDefaultsToLegacyAndRejectsMalformedSetting() {
        assertFalse(provisioner.nativeAdoptionStatus(new HashMap<>()));
        try {
            provisioner.nativeAdoptionStatus(Map.of("host", Map.of("native_adoption_status", "TRUE")));
            org.junit.Assert.fail("noncanonical opt-in must fail closed");
        } catch (IllegalArgumentException expected) {
            // Invalid configuration must not silently choose legacy behavior.
        }
    }

    @Spy
    @InjectMocks
    private ExternalPathPayloadProvisioner provisioner;

    @Mock
    private UserVmDao userVmDao;

    @Mock
    private VMInstanceDao vmInstanceDao;

    @Mock
    private HostDao hostDao;

    @Mock
    private HypervisorGuruManager hypervisorGuruManager;

    @Mock
    private HypervisorGuru hypervisorGuru;

    @Mock
    private Logger logger;

    @Mock
    private ExtensionsManager extensionsManager;

    @Mock
    private ExtensionHelper extensionHelper;

    private File tempDir;
    private File tempDataDir;
    private Properties testProperties;
    private File testScript;

    @Before
    public void setUp() throws IOException {
        tempDir = Files.createTempDirectory("extensions-test").toFile();
        tempDataDir = Files.createTempDirectory("extensions-data-test").toFile();

        testScript = new File(tempDir, "test-extension.sh");
        testScript.createNewFile();
        resetTestScript();

        testProperties = new Properties();
        testProperties.setProperty("extensions.deployment.mode", "developer");

        ReflectionTestUtils.setField(provisioner, "extensionsDirectory", tempDir.getAbsolutePath());
        ReflectionTestUtils.setField(provisioner, "extensionsDataDirectory", tempDataDir.getAbsolutePath());

        try (MockedStatic<PropertiesUtil> propertiesUtilMock = Mockito.mockStatic(PropertiesUtil.class)) {
            File mockPropsFile = mock(File.class);
            propertiesUtilMock.when(() -> PropertiesUtil.findConfigFile(anyString())).thenReturn(mockPropsFile);
        }
    }

    @After
    public void tearDown() {
        if (tempDir != null && tempDir.exists()) {
            deleteDirectory(tempDir);
        }
        if (tempDataDir != null && tempDataDir.exists()) {
            deleteDirectory(tempDataDir);
        }
    }

    private void deleteDirectory(File dir) {
        if (dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File file : files) {
                    deleteDirectory(file);
                }
            }
        }
        dir.delete();
    }

    private void resetTestScript() {
        testScript.setExecutable(true);
        testScript.setReadable(true);
        testScript.setWritable(true);
    }

    @Test
    public void testLoadAccessDetails() {
        Map<String, Map<String, String>> externalDetails = new HashMap<>();
        externalDetails.put(ApiConstants.EXTENSION, Map.of("key1", "value1"));

        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        when(vmTO.getName()).thenReturn("test-vm");

        Map<String, Object> result = provisioner.loadAccessDetails(externalDetails, vmTO);

        assertNotNull(result);
        assertEquals(externalDetails, result.get(ApiConstants.EXTERNAL_DETAILS));
        assertEquals("test-uuid", result.get(ApiConstants.VIRTUAL_MACHINE_ID));
        assertEquals("test-vm", result.get(ApiConstants.VIRTUAL_MACHINE_NAME));
        assertEquals(vmTO, result.get("cloudstack.vm.details"));
    }

    @Test
    public void testLoadAccessDetailsWithNullExternalDetails() {
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        when(vmTO.getName()).thenReturn("test-vm");

        Map<String, Object> result = provisioner.loadAccessDetails(null, vmTO);

        assertNotNull(result);
        assertNull(result.get(ApiConstants.EXTERNAL_DETAILS));
        assertEquals("test-uuid", result.get(ApiConstants.VIRTUAL_MACHINE_ID));
        assertEquals("test-vm", result.get(ApiConstants.VIRTUAL_MACHINE_NAME));
    }

    @Test
    public void testLoadAccessDetails_WithCaller() {
        Map<String, Map<String, String>> externalDetails = new HashMap<>();
        externalDetails.put(ApiConstants.EXTENSION, Map.of("key1", "value1"));
        externalDetails.put(ApiConstants.CALLER, Map.of("key2", "value2"));
        Map<String, Object> result = provisioner.loadAccessDetails(externalDetails, null);

        assertNotNull(result);
        assertNotNull(result.get(ApiConstants.EXTERNAL_DETAILS));
        assertNotNull(((Map<String, String>) result.get(ApiConstants.EXTERNAL_DETAILS)).get(ApiConstants.EXTENSION));
        assertNotNull(result.get(ApiConstants.CALLER));
        assertNull(result.get(VmDetailConstants.CLOUDSTACK_VM_DETAILS));
    }

    @Test
    public void testGetExtensionCheckedPathValidFile() {
        String result = provisioner.getExtensionCheckedPath("test-extension", "test-extension.sh");

        assertEquals(testScript.getAbsolutePath(), result);
    }

    @Test
    public void testGetExtensionCheckedPathFileNotExists() {
        String result = provisioner.getExtensionCheckedPath("test-extension", "nonexistent.sh");

        assertNull(result);
    }

    @Test
    public void testGetExtensionCheckedPathNoExecutePermissions() {
        testScript.setExecutable(false);
        String result = provisioner.getExtensionCheckedPath("test-extension", "test-extension.sh");
        assertNull(result);
        Mockito.verify(logger).error("{} is not executable", "Entry point [" + testScript.getAbsolutePath() + "] for extension: test-extension");
    }

    @Test
    public void testGetExtensionCheckedPathNoReadPermissions() {
        testScript.setWritable(false);
        testScript.setReadable(false);
        Assume.assumeFalse("Skipping test as file can not be marked unreadable", testScript.canRead());
        String result = provisioner.getExtensionCheckedPath("test-extension", "test-extension.sh");
        assertNull(result);
        Mockito.verify(logger).error("{} is not readable", "Entry point [" + testScript.getAbsolutePath() + "] for extension: test-extension");
    }

    @Test
    public void testCheckExtensionsDirectoryValid() {
        boolean result = provisioner.checkExtensionsDirectory();
        assertTrue(result);
    }

    @Test
    public void testCheckExtensionsDirectoryInvalid() {
        ReflectionTestUtils.setField(provisioner, "extensionsDirectory", "/nonexistent/path");

        boolean result = provisioner.checkExtensionsDirectory();
        assertFalse(result);
    }

    @Test
    public void testCreateOrCheckExtensionsDataDirectory() throws ConfigurationException {
        provisioner.createOrCheckExtensionsDataDirectory();
        Mockito.verify(logger).info("Extensions data directory path: {}", tempDataDir.getAbsolutePath());
    }

    @Test(expected = ConfigurationException.class)
    public void testCreateOrCheckExtensionsDataDirectoryCreateThrowsExceptionFail() throws ConfigurationException {
        ReflectionTestUtils.setField(provisioner, "extensionsDataDirectory", "/nonexistent/path");
        try(MockedStatic<Files> filesMock = Mockito.mockStatic(Files.class)) {
            filesMock.when(() -> Files.createDirectories(any())).thenThrow(new IOException("fail"));
            provisioner.createOrCheckExtensionsDataDirectory();
        }
    }

    @Test(expected = ConfigurationException.class)
    public void testCreateOrCheckExtensionsDataDirectoryNoCreateFail() throws ConfigurationException {
        ReflectionTestUtils.setField(provisioner, "extensionsDataDirectory", "/nonexistent/path");
        try(MockedStatic<Files> filesMock = Mockito.mockStatic(Files.class)) {
            filesMock.when(() -> Files.createDirectories(any())).thenReturn(mock(Path.class));
            provisioner.createOrCheckExtensionsDataDirectory();
        }
    }

    @Test
    public void testGetExtensionPath() {
        String result = provisioner.getExtensionPath("test-extension.sh");
        String expected = tempDir.getAbsolutePath() + File.separator + "test-extension.sh";
        assertEquals(expected, result);
    }

    @Test
    public void testGetChecksumForExtensionPath() {
        String result = provisioner.getChecksumForExtensionPath("test-extension", "test-extension.sh");

        assertNotNull(result);
    }

    @Test
    public void testGetChecksumForExtensionPath_InvalidFile() {
        String result = provisioner.getChecksumForExtensionPath("test-extension", "nonexistent.sh");

        assertNull(result);
    }

    @Test
    public void testPrepareExternalProvisioning() {
        try (MockedStatic<Script> scriptMock = Mockito.mockStatic(Script.class)) {
            scriptMock.when(() -> Script.findScript(anyString(), anyString())).thenReturn(testScript.getAbsolutePath());

            PrepareExternalProvisioningCommand cmd = mock(PrepareExternalProvisioningCommand.class);
            VirtualMachineTO vmTO = new VirtualMachineTO(1, "test-vm", VirtualMachine.Type.User, 1, 1000, 256,
                    512, VirtualMachineTemplate.BootloaderType.HVM, "OS", false, false, "Pass");
            vmTO.setUuid("test-uuid");

            when(cmd.getVirtualMachineTO()).thenReturn(vmTO);
            when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
            when(cmd.getWait()).thenReturn(30);

            doReturn(new Pair<>(true, "{\"nics\":[{\"uuid\":\"test-net-uuid\",\"mac\":\"00:00:00:01:02:03\"}]}")).when(provisioner)
                .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

            PrepareExternalProvisioningAnswer answer = provisioner.prepareExternalProvisioning(
                "host-name", "test-extension", "test-extension.sh", cmd);

            assertTrue(answer.getResult());
            assertEquals("test-net-uuid", answer.getVirtualMachineTO().getNics()[0].getNetworkUuid());
            assertEquals("00:00:00:01:02:03", answer.getVirtualMachineTO().getNics()[0].getMac());
        }
    }

    @Test
    public void testPrepareExternalProvisioning_ExtensionNotConfigured() {
        PrepareExternalProvisioningCommand cmd = mock(PrepareExternalProvisioningCommand.class);

        String extensionName = "test-extension";
        String hostName = "host-name";
        PrepareExternalProvisioningAnswer answer = provisioner.prepareExternalProvisioning(
            hostName, extensionName, "nonexistent.sh", cmd);

        assertFalse(answer.getResult());
        assertNotNull(answer);
        assertEquals(String.format("Extension: %s not configured for host: %s", extensionName, hostName), answer.getDetails());
    }

    @Test
    public void testStartInstance() {
        StartCommand cmd = mock(StartCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
        when(cmd.getWait()).thenReturn(30);

        doReturn(new Pair<>(true, "{\"status\": \"success\", \"message\": \"Instance started\"}")).when(provisioner)
            .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        StartAnswer answer = provisioner.startInstance("host-name", "test-extension", "test-extension.sh", cmd);

        assertTrue(answer.getResult());
        Mockito.verify(logger).debug("Starting VM test-uuid on the external system");
    }

    @Test
    public void testStartInstanceDeploy() {
        StartCommand cmd = mock(StartCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        Map<String, String> details = new HashMap<>();
        details.put("deployvm", "true");
        when(vmTO.getDetails()).thenReturn(details);
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
        when(cmd.getWait()).thenReturn(30);

        doReturn(new Pair<>(true, "{\"status\": \"success\", \"message\": \"Instance started\"}")).when(provisioner)
                .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        StartAnswer answer = provisioner.startInstance("host-name", "test-extension", "test-extension.sh", cmd);

        assertTrue(answer.getResult());
        Mockito.verify(logger).debug("Deploying VM test-uuid on the external system");
    }

    @Test
    public void testStartInstanceError() {
        StartCommand cmd = mock(StartCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
        when(cmd.getWait()).thenReturn(30);

        doReturn(new Pair<>(false, "{\"error\": \"Instance failed to start\"}")).when(provisioner)
                .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        StartAnswer answer = provisioner.startInstance("host-name", "test-extension", "test-extension.sh", cmd);

        assertFalse(answer.getResult());
        assertEquals("{\"error\": \"Instance failed to start\"}", answer.getDetails());
        Mockito.verify(logger).debug("Starting VM test-uuid on the external system failed: {\"error\": \"Instance failed to start\"}");
    }

    @Test
    public void testStopInstance() {
        StopCommand cmd = mock(StopCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
        when(cmd.getWait()).thenReturn(30);

        doReturn(new Pair<>(true, "success")).when(provisioner)
            .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        StopAnswer answer = provisioner.stopInstance("host-name", "test-extension", "test-extension.sh", cmd);

        assertTrue(answer.getResult());
    }

    private StopCommand powerSyncStop(Map<String, HostVmStateReportEntry> reportOfItsHost) {
        StopCommand cmd = mock(StopCommand.class);
        when(cmd.getVmName()).thenReturn("i-2-6-VM");
        when(cmd.checkBeforeCleanup()).thenReturn(true);
        HostVO host = mock(HostVO.class);
        Mockito.lenient().when(host.getId()).thenReturn(1L);
        Mockito.lenient().when(host.getClusterId()).thenReturn(7L);
        when(hostDao.findByGuid("host-guid")).thenReturn(host);
        doReturn(reportOfItsHost).when(provisioner).getVmPowerStates(eq(host), any(), anyString(), anyString());
        return cmd;
    }

    private Map<String, HostVmStateReportEntry> report(VirtualMachine.PowerState state) {
        Map<String, HostVmStateReportEntry> states = new HashMap<>();
        states.put("i-2-6-VM", new HostVmStateReportEntry(state, "host-1"));
        return states;
    }

    private void neverCallsTheExtensionToStop() {
        verify(provisioner, never()).executeExternalCommand(anyString(), eq("stop"), anyMap(), anyInt(), anyString(), anyString());
    }

    @Test
    public void powerSyncStopOfInstanceThatIsOffIsAcknowledgedWithoutStopping() {
        StopCommand cmd = powerSyncStop(report(VirtualMachine.PowerState.PowerOff));

        assertTrue(provisioner.stopInstance("host-guid", "test-extension", "test-extension.sh", cmd).getResult());

        neverCallsTheExtensionToStop();
    }

    @Test
    public void powerSyncStopOfInstanceThatWasStartedAgainIsRefusedWithoutStopping() {
        StopCommand cmd = powerSyncStop(report(VirtualMachine.PowerState.PowerOn));

        StopAnswer answer = provisioner.stopInstance("host-guid", "test-extension", "test-extension.sh", cmd);

        assertFalse(answer.getResult());
        assertEquals("vm is still running on host", answer.getDetails());
        neverCallsTheExtensionToStop();
    }

    @Test
    public void powerSyncStopIsRefusedWithoutStoppingWhenThePowerReportFails() {
        StopCommand cmd = powerSyncStop(null);

        assertFalse(provisioner.stopInstance("host-guid", "test-extension", "test-extension.sh", cmd).getResult());

        neverCallsTheExtensionToStop();
    }

    @Test
    public void powerSyncStopOfInstanceWithUnknownPowerIsRefusedWithoutStopping() {
        StopCommand cmd = powerSyncStop(report(VirtualMachine.PowerState.PowerUnknown));

        assertFalse(provisioner.stopInstance("host-guid", "test-extension", "test-extension.sh", cmd).getResult());

        neverCallsTheExtensionToStop();
    }

    private HostVO hostThatLastReportedTheInstance(Long clusterId, VirtualMachine.PowerState state) {
        VMInstanceVO instance = mock(VMInstanceVO.class);
        when(instance.getPowerHostId()).thenReturn(2L);
        when(vmInstanceDao.findVMByInstanceName("i-2-6-VM")).thenReturn(instance);
        HostVO reporter = mock(HostVO.class);
        when(reporter.getClusterId()).thenReturn(clusterId);
        when(hostDao.findById(2L)).thenReturn(reporter);
        Mockito.lenient().doReturn(report(state)).when(provisioner).getVmPowerStates(eq(reporter), any(), anyString(), anyString());
        return reporter;
    }

    @Test
    public void powerSyncStopOfInstanceMovedWhileOffIsAcknowledgedFromTheHostThatReportedIt() {
        StopCommand cmd = powerSyncStop(new HashMap<>());
        hostThatLastReportedTheInstance(7L, VirtualMachine.PowerState.PowerOff);

        assertTrue(provisioner.stopInstance("host-guid", "test-extension", "test-extension.sh", cmd).getResult());

        neverCallsTheExtensionToStop();
    }

    @Test
    public void powerSyncStopDoesNotTrustAReportFromAnotherCluster() {
        StopCommand cmd = powerSyncStop(new HashMap<>());
        HostVO reporter = hostThatLastReportedTheInstance(8L, VirtualMachine.PowerState.PowerOff);

        assertFalse(provisioner.stopInstance("host-guid", "test-extension", "test-extension.sh", cmd).getResult());

        verify(provisioner, never()).getVmPowerStates(eq(reporter), any(), anyString(), anyString());
        neverCallsTheExtensionToStop();
    }

    @Test
    public void testRebootInstance() {
        RebootCommand cmd = mock(RebootCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
        when(cmd.getWait()).thenReturn(30);

        doReturn(new Pair<>(true, "success")).when(provisioner)
            .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        RebootAnswer answer = provisioner.rebootInstance("host-name", "test-extension", "test-extension.sh", cmd);

        assertTrue(answer.getResult());
    }

    @Test
    public void testExpungeInstance() {
        StopCommand cmd = mock(StopCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(vmTO.getUuid()).thenReturn("test-uuid");
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
        when(cmd.getWait()).thenReturn(30);

        doReturn(new Pair<>(true, "success")).when(provisioner)
            .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        StopAnswer answer = provisioner.expungeInstance("host-name", "test-extension", "test-extension.sh", cmd);

        assertTrue(answer.getResult());
    }

    @Test
    public void testGetHostVmStateReport() {
        HostVO host = mock(HostVO.class);
        when(hostDao.findById(anyLong())).thenReturn(host);

        UserVmVO vm = mock(UserVmVO.class);
        when(vm.getUuid()).thenReturn("test-uuid");
        when(vm.getInstanceName()).thenReturn("test-instance");

        List<UserVmVO> vms = new ArrayList<>();
        vms.add(vm);
        when(userVmDao.listByHostId(anyLong())).thenReturn(vms);
        when(userVmDao.listByLastHostId(anyLong())).thenReturn(new ArrayList<>());

        when(hypervisorGuruManager.getGuru(Hypervisor.HypervisorType.External)).thenReturn(hypervisorGuru);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(hypervisorGuru.implement(any(VirtualMachineProfile.class))).thenReturn(vmTO);

        doReturn(new Pair<>(true, "PowerOn")).when(provisioner)
            .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        Map<String, HostVmStateReportEntry> result = provisioner.getHostVmStateReport(1L, "test-extension", "test-extension.sh");

        assertNotNull(result);
        assertEquals(1, result.size());
        assertTrue(result.containsKey("test-instance"));
    }

    @Test
    public void testGetHostVmStateReportHostNotFound() {
        Map<String, HostVmStateReportEntry> result = provisioner.getHostVmStateReport(1L, "test-extension", "test-extension.sh");

        assertNotNull(result);
        assertTrue(result.isEmpty());
        Mockito.verify(logger).error("Host with ID: {} not found", 1L);
    }

    @Test
    public void testRunCustomAction() {
        RunCustomActionCommand cmd = mock(RunCustomActionCommand.class);
        when(cmd.getActionName()).thenReturn("test-action");
        when(cmd.getParameters()).thenReturn(new HashMap<>());
        when(cmd.getExternalDetails()).thenReturn(new HashMap<>());
        when(cmd.getWait()).thenReturn(30);

        doReturn(new Pair<>(true, "success")).when(provisioner)
            .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());

        RunCustomActionAnswer answer = provisioner.runCustomAction("host-name", "test-extension", "test-extension.sh", cmd);

        assertTrue(answer.getResult());
        Mockito.verify(logger).debug("Executing custom action '{}' in the external system", "test-action");
    }

    @Test
    public void testPrepareExtensionPath() throws IOException {
        try (MockedStatic<Script> scriptMock = Mockito.mockStatic(Script.class)) {
            File mockScript = new File(tempDir, "provisioner.sh");
            mockScript.createNewFile();
            scriptMock.when(() -> Script.findScript(anyString(), anyString())).thenReturn(mockScript.getAbsolutePath());

            provisioner.prepareExtensionPath("test-extension", true, "test-extension-new.sh");

            File createdFile = new File(tempDir, "test-extension-new.sh");
            assertTrue(createdFile.exists());
        }
    }

    @Test
    public void testPrepareExtensionPathNotUserDefined() {
        provisioner.prepareExtensionPath("test-extension", false, "test-extension-builtin.sh");
        File createdFile = new File(tempDir, "test-extension-builtin.sh");
        assertFalse(createdFile.exists());
    }

    @Test
    public void testPrepareExtensionPathNotBashScript() {
        provisioner.prepareExtensionPath("test-extension", true, "test-extension.txt");

        File createdFile = new File(tempDir, "test-extension.txt");
        assertFalse(createdFile.exists());
    }

    @Test
    public void testPrepareExtensionPathFileAlreadyExists() {
        File existingFile = new File(tempDir, "test-extension.sh");

        provisioner.prepareExtensionPath("test-extension", true, "test-extension.sh");

        assertTrue(existingFile.exists());
    }

    @Test
    public void testCleanupExtensionPath() throws IOException {
        String extensionDirName = Extension.getDirectoryName("test-extension");
        File extensionDir = new File(tempDir, extensionDirName);
        extensionDir.mkdirs();
        File testFile = new File(extensionDir, "test-file.txt");
        testFile.createNewFile();

        provisioner.cleanupExtensionPath("test-extension", extensionDirName + "/test-file.txt");

        assertFalse(testFile.exists());
    }

    @Test
    public void testCleanupExtensionData() throws IOException {
        File extensionDataDir = new File(tempDataDir, "test-extension");
        extensionDataDir.mkdirs();
        File testFile = new File(extensionDataDir, "test-file.txt");
        testFile.createNewFile();

        provisioner.cleanupExtensionData("test-extension", 1, true);

        assertFalse(extensionDataDir.exists());
    }

    @Test
    public void testExecuteExternalCommand() throws IOException {
        String scriptContent = "#!/bin/bash\nif grep -q '{\"test\":\"value\"}' \"$2\"; then\necho 'success'\nexit 0\nelse\necho 'fail'\nexit 1\nfi";
        Files.write(testScript.toPath(), scriptContent.getBytes());

        Map<String, Object> accessDetails = new HashMap<>();
        accessDetails.put("test", "value");

        Pair<Boolean, String> result = provisioner.executeExternalCommand(
            "test-extension", "test-action", accessDetails, 30, "Test error", testScript.getAbsolutePath());

        assertTrue(result.first());
        assertTrue(result.second().contains("success"));
    }

    @Test
    public void testExecuteExternalCommandFileNotExecutable() {
        Map<String, Object> accessDetails = new HashMap<>();

        Pair<Boolean, String> result = provisioner.executeExternalCommand(
            "test-extension", "test-action", accessDetails, 30, "Test error", "/nonexistent/path");

        assertFalse(result.first());
        assertEquals("File is not executable", result.second());
    }

    @Test
    public void deleteExtensionPayloadFile_DeletesFile_WhenActionIsTrivial() {
        String extensionName = "test-extension";
        String action = "status"; // in TRIVIAL_ACTIONS
        String payloadFileName = "/tmp/test-payload.json";

        try (MockedStatic<FileUtil> fileUtilMock = Mockito.mockStatic(FileUtil.class)) {
            provisioner.deleteExtensionPayloadFile(extensionName, action, payloadFileName);

            fileUtilMock.verify(() -> FileUtil.deletePath(payloadFileName));
            Mockito.verify(logger).trace(
                    "Deleting payload file: {} for extension: {}, action: {}, file: {}",
                    payloadFileName, extensionName, action
            );
        }
    }

    @Test
    public void deleteExtensionPayloadFile_DoesNothing_WhenActionIsNotTrivial() {
        String extensionName = "test-extension";
        String action = "start";
        String payloadFileName = "/tmp/test-payload.json";

        try (MockedStatic<FileUtil> fileUtilMock = Mockito.mockStatic(FileUtil.class)) {
            provisioner.deleteExtensionPayloadFile(extensionName, action, payloadFileName);

            fileUtilMock.verifyNoInteractions();
            Mockito.verify(logger, Mockito.never()).trace(anyString(), any(), any(), any(), any());
        }
    }

    @Test
    public void prepareExternalPayloadCreatesFileInNewDirectory() throws IOException {
        String extensionName = "test-extension";
        Map<String, Object> details = Map.of("key", "value");
        String result = provisioner.prepareExternalPayload(extensionName, details);
        assertNotNull(result);
        Path payloadFile = Paths.get(result);
        assertTrue(Files.exists(payloadFile));
        assertTrue(Files.isRegularFile(payloadFile));
        assertEquals("{\"key\":\"value\"}", Files.readString(payloadFile));
    }

    @Test
    public void prepareExternalPayloadCreatesFileInExistingDirectory() throws IOException {
        String extensionName = "test-extension";
        Map<String, Object> details = Map.of("key", "value");
        Path existingDir = Paths.get(tempDataDir.getAbsolutePath(), extensionName);
        Files.createDirectories(existingDir);
        doNothing().when(provisioner).scheduleExtensionPayloadDirectoryCleanup(extensionName);
        String result = provisioner.prepareExternalPayload(extensionName, details);
        assertNotNull(result);
        Path payloadFile = Paths.get(result);
        assertTrue(Files.exists(payloadFile));
        assertTrue(Files.isRegularFile(payloadFile));
        assertEquals("{\"key\":\"value\"}", Files.readString(payloadFile));
    }

    @Test
    public void prepareExternalPayloadSchedulesCleanupForExistingDirectory() throws IOException {
        String extensionName = "test-extension";
        Map<String, Object> details = Map.of("key", "value");
        Path existingDir = Paths.get(tempDataDir.getAbsolutePath(), extensionName);
        Files.createDirectories(existingDir);
        doNothing().when(provisioner).scheduleExtensionPayloadDirectoryCleanup(extensionName);
        provisioner.prepareExternalPayload(extensionName, details);
    }

    @Test(expected = IOException.class)
    public void prepareExternalPayloadThrowsExceptionWhenFileCannotBeWritten() throws IOException {
        String extensionName = "test-extension";
        Map<String, Object> details = Map.of("key", "value");
        Path existingDir = Paths.get(tempDataDir.getAbsolutePath(), extensionName);
        Files.createDirectories(existingDir);
        doNothing().when(provisioner).scheduleExtensionPayloadDirectoryCleanup(extensionName);
        Mockito.doThrow(IOException.class).when(provisioner).writePayloadFile(any(Path.class), anyString());
        provisioner.prepareExternalPayload(extensionName, details);
    }

    @Test
    public void prepareExternalPayloadCreatesTheFileOwnerOnly() throws IOException {
        Map<String, Object> details = Map.of("content", "c2VjcmV0");
        Path payloadFile = Paths.get(provisioner.prepareExternalPayload("test-extension", details));
        Assume.assumeTrue(payloadFile.getFileSystem().supportedFileAttributeViews().contains("posix"));
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(payloadFile));
        assertEquals("{\"content\":\"c2VjcmV0\"}", Files.readString(payloadFile));
    }

    @Test(expected = java.nio.file.FileAlreadyExistsException.class)
    public void writePayloadFileNeverReusesAnExistingFile() throws IOException {
        Path existing = Files.createFile(Paths.get(tempDataDir.getAbsolutePath(), "taken.json"));
        provisioner.writePayloadFile(existing, "{}");
    }

    @Test
    public void getPowerStateFromStringReturnsPowerOnForValidInput() {
        VirtualMachine.PowerState result = provisioner.getPowerStateFromString("PowerOn");
        assertEquals(VirtualMachine.PowerState.PowerOn, result);
    }

    @Test
    public void getPowerStateFromStringReturnsPowerOffForValidInput() {
        VirtualMachine.PowerState result = provisioner.getPowerStateFromString("PowerOff");
        assertEquals(VirtualMachine.PowerState.PowerOff, result);
    }

    @Test
    public void getPowerStateFromStringReturnsPowerUnknownForInvalidInput() {
        VirtualMachine.PowerState result = provisioner.getPowerStateFromString("InvalidState");
        assertEquals(VirtualMachine.PowerState.PowerUnknown, result);
    }

    @Test
    public void getPowerStateFromStringReturnsPowerUnknownForBlankInput() {
        VirtualMachine.PowerState result = provisioner.getPowerStateFromString("");
        assertEquals(VirtualMachine.PowerState.PowerUnknown, result);
    }

    @Test
    public void parsePowerStateFromResponseReturnsPowerOnForValidJson() {
        String response = "{\"power_state\":\"PowerOn\"}";
        UserVmVO vm = mock(UserVmVO.class);
        VirtualMachine.PowerState result = provisioner.parsePowerStateFromResponse(vm, response);
        assertEquals(VirtualMachine.PowerState.PowerOn, result);
    }

    @Test
    public void parsePowerStateFromResponseReturnsPowerOffForValidJson() {
        String response = "{\"power_state\":\"PowerOff\"}";
        UserVmVO vm = mock(UserVmVO.class);
        VirtualMachine.PowerState result = provisioner.parsePowerStateFromResponse(vm, response);
        assertEquals(VirtualMachine.PowerState.PowerOff, result);
    }

    @Test
    public void parsePowerStateFromResponseReturnsPowerUnknownForInvalidJson() {
        String response = "{\"invalid_key\":\"value\"}";
        UserVmVO vm = mock(UserVmVO.class);
        VirtualMachine.PowerState result = provisioner.parsePowerStateFromResponse(vm, response);
        assertEquals(VirtualMachine.PowerState.PowerUnknown, result);
    }

    @Test
    public void parsePowerStateFromResponseReturnsPowerUnknownForMalformedJson() {
        String response = "{power_state:PowerOn";
        UserVmVO vm = mock(UserVmVO.class);
        VirtualMachine.PowerState result = provisioner.parsePowerStateFromResponse(vm, response);
        assertEquals(VirtualMachine.PowerState.PowerUnknown, result);
    }

    @Test
    public void parsePowerStateFromResponseReturnsPowerUnknownForBlankResponse() {
        String response = "";
        UserVmVO vm = mock(UserVmVO.class);
        VirtualMachine.PowerState result = provisioner.parsePowerStateFromResponse(vm, response);
        assertEquals(VirtualMachine.PowerState.PowerUnknown, result);
    }

    @Test
    public void parsePowerStateFromResponseReturnsPowerStateForPlainTextResponse() {
        String response = "PowerOn";
        UserVmVO vm = mock(UserVmVO.class);
        VirtualMachine.PowerState result = provisioner.parsePowerStateFromResponse(vm, response);
        assertEquals(VirtualMachine.PowerState.PowerOn, result);
    }

    @Test
    public void getVirtualMachineTOReturnsNullWhenVmIsNull() {
        VirtualMachineTO result = provisioner.getVirtualMachineTO(null);
        assertNull(result);
    }

    @Test
    public void getVmPowerStatesReturnsValidStatesWhenResponseIsSuccessful() {
        Host host = mock(Host.class);
        when(host.getId()).thenReturn(1L);
        when(host.getName()).thenReturn("test-host");

        Map<String, Map<String, String>> accessDetails = new HashMap<>();
        doReturn(new Pair<>(true, "{\"status\":\"success\",\"power_state\":{\"vm1\":\"PowerOn\",\"vm2\":\"PowerOff\"}}"))
            .when(provisioner).getInstanceStatusesOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        Map<String, HostVmStateReportEntry> result = provisioner.getVmPowerStates(host, accessDetails, "test-extension", "test-path");

        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals(VirtualMachine.PowerState.PowerOn, result.get("vm1").getState());
        assertEquals(VirtualMachine.PowerState.PowerOff, result.get("vm2").getState());
    }

    @Test
    public void getVmPowerStatesReturnsNullWhenResponseIsFailure() {
        Host host = mock(Host.class);
        when(host.getName()).thenReturn("test-host");

        Map<String, Map<String, String>> accessDetails = new HashMap<>();
        doReturn(new Pair<>(false, "Error")).when(provisioner)
            .getInstanceStatusesOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        Map<String, HostVmStateReportEntry> result = provisioner.getVmPowerStates(host, accessDetails, "test-extension", "test-path");
        assertNull(result);
    }

    @Test
    public void getVirtualMachineTOReturnsValidTOWhenVmIsNotNull() {
        VirtualMachine vm = mock(VirtualMachine.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(hypervisorGuruManager.getGuru(Hypervisor.HypervisorType.External)).thenReturn(hypervisorGuru);
        when(hypervisorGuru.implement(any(VirtualMachineProfile.class))).thenReturn(vmTO);
        VirtualMachineTO result = provisioner.getVirtualMachineTO(vm);
        assertNotNull(result);
        assertEquals(vmTO, result);
        Mockito.verify(hypervisorGuruManager).getGuru(Hypervisor.HypervisorType.External);
        Mockito.verify(hypervisorGuru).implement(any(VirtualMachineProfile.class));
    }

    @Test
    public void getInstanceConsoleReturnsAnswerWhenConsoleDetailsAreValid() {
        GetExternalConsoleCommand cmd = mock(GetExternalConsoleCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(vmTO.getUuid()).thenReturn("test-uuid");

        Map<String, Object> accessDetails = new HashMap<>();
        when(provisioner.loadAccessDetails(any(), eq(vmTO))).thenReturn(accessDetails);

        String validOutput = "{\"console\":{\"host\":\"127.0.0.1\",\"port\":5900,\"password\":\"pass\",\"protocol\":\"vnc\"}}";
        doReturn(new Pair<>(true, validOutput)).when(provisioner)
                .getInstanceConsoleOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        GetExternalConsoleAnswer result = provisioner.getInstanceConsole("host-name", "test-extension", "test-extension.sh", cmd);

        assertNotNull(result);
        assertEquals("127.0.0.1", result.getHost());
        Integer port = 5900;
        assertEquals(port, result.getPort());
        assertEquals("pass", result.getPassword());
        assertEquals("vnc", result.getProtocol());
    }

    @Test
    public void getInstanceConsoleReturnsErrorWhenExtensionNotConfigured() {
        GetExternalConsoleCommand cmd = mock(GetExternalConsoleCommand.class);
        when(provisioner.getExtensionCheckedPath(anyString(), anyString())).thenReturn(null);

        String extensionName = "test-extension";
        String hostName = "host-name";
        GetExternalConsoleAnswer result = provisioner.getInstanceConsole(hostName,
                extensionName, "test-extension.sh", cmd);

        assertNotNull(result);
        assertEquals(String.format("Extension: %s not configured for host: %s", extensionName, hostName), result.getDetails());
    }

    @Test
    public void getInstanceConsoleReturnsErrorWhenExternalSystemFails() {
        GetExternalConsoleCommand cmd = mock(GetExternalConsoleCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(vmTO.getUuid()).thenReturn("test-uuid");

        doReturn(new Pair<>(false, "External system error")).when(provisioner)
                .getInstanceConsoleOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        GetExternalConsoleAnswer result = provisioner.getInstanceConsole("host-name", "test-extension", "test-extension.sh", cmd);

        assertNotNull(result);
        assertEquals("External system error", result.getDetails());
    }

    @Test
    public void getInstanceConsoleReturnsErrorWhenConsoleObjectIsMissing() {
        GetExternalConsoleCommand cmd = mock(GetExternalConsoleCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(vmTO.getUuid()).thenReturn("test-uuid");

        String invalidOutput = "{\"invalid_key\":\"value\"}";
        doReturn(new Pair<>(true, invalidOutput)).when(provisioner)
                .getInstanceConsoleOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        GetExternalConsoleAnswer result = provisioner.getInstanceConsole("host-name", "test-extension", "test-extension.sh", cmd);

        assertNotNull(result);
        assertEquals("Missing console object in output", result.getDetails());
    }

    @Test
    public void getInstanceConsoleReturnsErrorWhenRequiredFieldsAreMissing() {
        GetExternalConsoleCommand cmd = mock(GetExternalConsoleCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(vmTO.getUuid()).thenReturn("test-uuid");

        String incompleteOutput = "{\"console\":{\"host\":\"127.0.0.1\"}}";
        doReturn(new Pair<>(true, incompleteOutput)).when(provisioner)
                .getInstanceConsoleOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        GetExternalConsoleAnswer result = provisioner.getInstanceConsole("host-name", "test-extension", "test-extension.sh", cmd);

        assertNotNull(result);
        assertEquals("Missing required fields in output", result.getDetails());
    }

    @Test
    public void getInstanceConsoleReturnsErrorWhenOutputParsingFails() {
        GetExternalConsoleCommand cmd = mock(GetExternalConsoleCommand.class);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        when(cmd.getVirtualMachine()).thenReturn(vmTO);
        when(vmTO.getUuid()).thenReturn("test-uuid");

        String malformedOutput = "{console:invalid}";
        doReturn(new Pair<>(true, malformedOutput)).when(provisioner)
                .getInstanceConsoleOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        GetExternalConsoleAnswer result = provisioner.getInstanceConsole("host-name", "test-extension", "test-extension.sh", cmd);

        assertNotNull(result);
        assertEquals("Failed to parse output", result.getDetails());
    }

    @Test
    public void getInstanceConsoleOnExternalSystemReturnsSuccessWhenCommandExecutesSuccessfully() {
        String extensionName = "test-extension";
        String filename = "test-script.sh";
        String vmUUID = "test-vm-uuid";
        Map<String, Object> accessDetails = new HashMap<>();
        int wait = 30;

        doReturn(new Pair<>(true, "Console details")).when(provisioner)
            .executeExternalCommand(eq(extensionName), eq("getconsole"), eq(accessDetails), eq(wait), anyString(), eq(filename));

        Pair<Boolean, String> result = provisioner.getInstanceConsoleOnExternalSystem(extensionName, filename, vmUUID, accessDetails, wait);

        assertTrue(result.first());
        assertEquals("Console details", result.second());
    }

    @Test
    public void getInstanceConsoleOnExternalSystemReturnsFailureWhenCommandFails() {
        String extensionName = "test-extension";
        String filename = "test-script.sh";
        String vmUUID = "test-vm-uuid";
        Map<String, Object> accessDetails = new HashMap<>();
        int wait = 30;

        doReturn(new Pair<>(false, "Failed to get console")).when(provisioner)
            .executeExternalCommand(eq(extensionName), eq("getconsole"), eq(accessDetails), eq(wait), anyString(), eq(filename));

        Pair<Boolean, String> result = provisioner.getInstanceConsoleOnExternalSystem(extensionName, filename, vmUUID, accessDetails, wait);

        assertFalse(result.first());
        assertEquals("Failed to get console", result.second());
    }

    @Test
    public void getInstanceConsoleOnExternalSystemHandlesNullResponseGracefully() {
        String extensionName = "test-extension";
        String filename = "test-script.sh";
        String vmUUID = "test-vm-uuid";
        Map<String, Object> accessDetails = new HashMap<>();
        int wait = 30;

        doReturn(null).when(provisioner)
            .executeExternalCommand(eq(extensionName), eq("getconsole"), eq(accessDetails), eq(wait), anyString(), eq(filename));

        Pair<Boolean, String> result = provisioner.getInstanceConsoleOnExternalSystem(extensionName, filename, vmUUID, accessDetails, wait);

        assertNull(result);
    }

    @Test
    public void getSanitizedJsonStringForLogReturnsNullWhenInputIsNull() {
        String result = provisioner.getSanitizedJsonStringForLog(null);
        assertNull(result);
    }

    @Test
    public void getSanitizedJsonStringForLogReturnsEmptyWhenInputIsEmpty() {
        String result = provisioner.getSanitizedJsonStringForLog("");
        assertEquals("", result);
    }

    @Test
    public void getSanitizedJsonStringForLogReturnsSameStringWhenNoPasswordField() {
        String json = "{\"key\":\"value\"}";
        String result = provisioner.getSanitizedJsonStringForLog(json);
        assertEquals(json, result);
    }

    @Test
    public void getSanitizedJsonStringForLogMasksPasswordField() {
        String json = "{\"password\":\"secret\"}";
        String result = provisioner.getSanitizedJsonStringForLog(json);
        assertEquals("{\"password\":\"****\"}", result);
    }

    @Test
    public void getSanitizedJsonStringForLogHandlesMultiplePasswordFields() {
        String json = "{\"password\":\"secret\",\"nested\":{\"password\":\"anotherSecret\"}}";
        String result = provisioner.getSanitizedJsonStringForLog(json);
        assertEquals("{\"password\":\"****\",\"nested\":{\"password\":\"****\"}}", result);
    }

    @Test
    public void getSanitizedJsonStringForLogHandlesMalformedJsonGracefully() {
        String json = "{password:\"secret\"";
        String result = provisioner.getSanitizedJsonStringForLog(json);
        assertEquals("{password:\"secret\"", result);
    }

    @Test
    public void getExtensionConfigureErrorReturnsMessageWhenHostNameIsNotBlank() {
        String result = provisioner.getExtensionConfigureError("test-extension", "test-host");
        assertEquals("Extension: test-extension not configured for host: test-host", result);
    }

    @Test
    public void getExtensionConfigureErrorReturnsMessageWhenHostNameIsBlank() {
        String result = provisioner.getExtensionConfigureError("test-extension", "");
        assertEquals("Extension: test-extension not configured", result);
    }

    @Test
    public void getExtensionConfigureErrorReturnsMessageWhenHostNameIsNull() {
        String result = provisioner.getExtensionConfigureError("test-extension", null);
        assertEquals("Extension: test-extension not configured", result);
    }

    @Test
    public void getVmPowerStatesReturnsNullWhenResponseIsEmpty() {
        Host host = mock(Host.class);
        when(host.getName()).thenReturn("test-host");

        Map<String, Map<String, String>> accessDetails = new HashMap<>();
        doReturn(new Pair<>(true, "")).when(provisioner)
            .getInstanceStatusesOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        Map<String, HostVmStateReportEntry> result = provisioner.getVmPowerStates(host, accessDetails, "test-extension", "test-path");

        assertNull(result);
    }

    @Test
    public void getVmPowerStatesReturnsNullWhenResponseHasInvalidStatus() {
        Host host = mock(Host.class);
        when(host.getName()).thenReturn("test-host");

        Map<String, Map<String, String>> accessDetails = new HashMap<>();
        doReturn(new Pair<>(true, "{\"status\":\"failure\"}")).when(provisioner)
            .getInstanceStatusesOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        Map<String, HostVmStateReportEntry> result = provisioner.getVmPowerStates(host, accessDetails, "test-extension", "test-path");

        assertNull(result);
    }

    @Test
    public void getVmPowerStatesReturnsNullWhenPowerStateIsMissing() {
        Host host = mock(Host.class);
        when(host.getName()).thenReturn("test-host");

        Map<String, Map<String, String>> accessDetails = new HashMap<>();
        doReturn(new Pair<>(true, "{\"status\":\"success\"}")).when(provisioner)
            .getInstanceStatusesOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        Map<String, HostVmStateReportEntry> result = provisioner.getVmPowerStates(host, accessDetails, "test-extension", "test-path");

        assertNull(result);
    }

    @Test
    public void getVmPowerStatesReturnsNullWhenResponseIsMalformed() {
        Host host = mock(Host.class);
        when(host.getName()).thenReturn("test-host");

        Map<String, Map<String, String>> accessDetails = new HashMap<>();
        doReturn(new Pair<>(true, "{status:success")).when(provisioner)
            .getInstanceStatusesOnExternalSystem(anyString(), anyString(), anyString(), anyMap(), anyInt());

        Map<String, HostVmStateReportEntry> result = provisioner.getVmPowerStates(host, accessDetails, "test-extension", "test-path");

        assertNull(result);
    }

    @Test
    public void getInstanceStatusesOnExternalSystemReturnsSuccessWhenCommandExecutesSuccessfully() {
        doReturn(new Pair<>(true, "success")).when(provisioner)
            .executeExternalCommand(eq("test-extension"), eq("statuses"), anyMap(), eq(30), anyString(), eq("test-file"));

        Pair<Boolean, String> result = provisioner.getInstanceStatusesOnExternalSystem(
            "test-extension", "test-file", "test-host", new HashMap<>(), 30);

        assertTrue(result.first());
        assertEquals("success", result.second());
    }

    @Test
    public void getInstanceStatusesOnExternalSystemReturnsFailureWhenCommandFails() {
        doReturn(new Pair<>(false, "error")).when(provisioner)
            .executeExternalCommand(eq("test-extension"), eq("statuses"), anyMap(), eq(30), anyString(), eq("test-file"));

        Pair<Boolean, String> result = provisioner.getInstanceStatusesOnExternalSystem(
            "test-extension", "test-file", "test-host", new HashMap<>(), 30);

        assertFalse(result.first());
        assertEquals("error", result.second());
    }

    @Test
    public void getInstanceStatusesOnExternalSystemHandlesEmptyResponse() {
        doReturn(new Pair<>(true, "")).when(provisioner)
            .executeExternalCommand(eq("test-extension"), eq("statuses"), anyMap(), eq(30), anyString(), eq("test-file"));

        Pair<Boolean, String> result = provisioner.getInstanceStatusesOnExternalSystem(
            "test-extension", "test-file", "test-host", new HashMap<>(), 30);

        assertTrue(result.first());
        assertEquals("", result.second());
    }

    @Test
    public void getInstanceStatusesOnExternalSystemHandlesNullResponse() {
        doReturn(new Pair<>(true, null)).when(provisioner)
            .executeExternalCommand(eq("test-extension"), eq("statuses"), anyMap(), eq(30), anyString(), eq("test-file"));

        Pair<Boolean, String> result = provisioner.getInstanceStatusesOnExternalSystem(
            "test-extension", "test-file", "test-host", new HashMap<>(), 30);

        assertTrue(result.first());
        assertNull(result.second());
    }

    @Test
    public void getInstanceStatusesOnExternalSystemHandlesInvalidFilePath() {
        doReturn(new Pair<>(false, "File not found")).when(provisioner)
            .executeExternalCommand(eq("test-extension"), eq("statuses"), anyMap(), eq(30), anyString(), eq("invalid-file"));

        Pair<Boolean, String> result = provisioner.getInstanceStatusesOnExternalSystem(
            "test-extension", "invalid-file", "test-host", new HashMap<>(), 30);

        assertFalse(result.first());
        assertEquals("File not found", result.second());
    }

    private UserVmVO mockInstanceOnHost(String instanceName) {
        HostVO host = mock(HostVO.class);
        when(hostDao.findByGuid("External:guid")).thenReturn(host);
        VMInstanceVO instance = mock(VMInstanceVO.class);
        when(instance.getId()).thenReturn(7L);
        when(vmInstanceDao.findVMByInstanceName(instanceName)).thenReturn(instance);
        UserVmVO userVm = mock(UserVmVO.class);
        when(userVmDao.findById(7L)).thenReturn(userVm);
        when(extensionsManager.getExternalAccessDetails(host, null)).thenReturn(new HashMap<>());
        return userVm;
    }

    @Test
    public void checkInstanceReturnsThePowerStateOfTheInstance() {
        UserVmVO userVm = mockInstanceOnHost("i-2-1-VM");
        doReturn(VirtualMachine.PowerState.PowerOff).when(provisioner)
                .getVmPowerState(eq(userVm), anyMap(), eq("test-extension"), anyString());

        CheckVirtualMachineAnswer answer = provisioner.checkInstance("External:guid", "test-extension",
                "test-extension.sh", new CheckVirtualMachineCommand("i-2-1-VM"));

        assertTrue(answer.getResult());
        assertEquals(VirtualMachine.PowerState.PowerOff, answer.getState());
    }

    @Test
    public void checkInstanceFailsWhenThePowerStateIsUnknown() {
        UserVmVO userVm = mockInstanceOnHost("i-2-1-VM");
        doReturn(VirtualMachine.PowerState.PowerUnknown).when(provisioner)
                .getVmPowerState(eq(userVm), anyMap(), eq("test-extension"), anyString());

        CheckVirtualMachineAnswer answer = provisioner.checkInstance("External:guid", "test-extension",
                "test-extension.sh", new CheckVirtualMachineCommand("i-2-1-VM"));

        assertFalse(answer.getResult());
    }

    @Test
    public void checkInstanceFailsWhenTheInstanceIsNotFound() {
        when(vmInstanceDao.findVMByInstanceName("i-2-9-VM")).thenReturn(null);

        CheckVirtualMachineAnswer answer = provisioner.checkInstance("External:guid", "test-extension",
                "test-extension.sh", new CheckVirtualMachineCommand("i-2-9-VM"));

        assertFalse(answer.getResult());
    }

    @Test
    public void nicChangePassesExactMacDeviceAndVlanWithVmAccessContext() {
        UserVmVO userVm = mockInstanceOnHost("i-2-1-VM");
        when(userVm.getState()).thenReturn(VirtualMachine.State.Stopped);
        when(userVm.getHostId()).thenReturn(null);
        when(userVm.getLastHostId()).thenReturn(9L);
        HostVO host = hostDao.findByGuid("External:guid");
        when(host.getId()).thenReturn(9L);
        when(host.getClusterId()).thenReturn(3L);
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        doReturn(vmTO).when(provisioner).getVirtualMachineTO(userVm);
        Extension extension = mock(Extension.class);
        when(extension.getId()).thenReturn(4L);
        when(extensionHelper.getExtensionForCluster(anyLong())).thenReturn(extension);
        when(extensionHelper.isInstanceNicChangeSupported(4L)).thenReturn(true);
        NicTO nic = mock(NicTO.class);
        when(nic.getMac()).thenReturn("02:00:00:00:00:11");
        when(nic.getDeviceId()).thenReturn(2);
        when(nic.getBroadcastUri()).thenReturn(java.net.URI.create("vlan://101"));
        org.mockito.ArgumentCaptor<Map> payload = org.mockito.ArgumentCaptor.forClass(Map.class);
        doReturn(new Pair<>(true, "ok")).when(provisioner).executeExternalCommand(
                eq("test-extension"), eq("plugnic"), payload.capture(), anyInt(), anyString(), anyString());
        PlugNicAnswer answer = provisioner.plugInstanceNic("External:guid", "test-extension", "test-extension.sh",
                new PlugNicCommand(nic, "i-2-1-VM", VirtualMachine.Type.User));
        assertTrue(answer.getResult());
        Map parameters = (Map)payload.getValue().get("parameters");
        Map nicData = (Map)parameters.get("nic");
        assertEquals("02:00:00:00:00:11", nicData.get("mac"));
        assertEquals(2, nicData.get("deviceId"));
        assertEquals("vlan://101", nicData.get("broadcastUri"));
        assertEquals("stopped", parameters.get("expectedpowerstate"));

        when(userVm.getState()).thenReturn(VirtualMachine.State.Running);
        when(userVm.getHostId()).thenReturn(9L);
        assertFalse(provisioner.plugInstanceNic("External:guid", "test-extension", "test-extension.sh",
                new PlugNicCommand(nic, "i-2-1-VM", VirtualMachine.Type.User)).getResult());
        when(extensionHelper.isInstanceNicHotplugSupported(4L)).thenReturn(true);
        assertTrue(provisioner.plugInstanceNic("External:guid", "test-extension", "test-extension.sh",
                new PlugNicCommand(nic, "i-2-1-VM", VirtualMachine.Type.User)).getResult());
        parameters = (Map)payload.getValue().get("parameters");
        assertEquals("running", parameters.get("expectedpowerstate"));
        doReturn(new Pair<>(false, "Timeout")).when(provisioner).executeExternalCommand(
                eq("test-extension"), eq("plugnic"), anyMap(), anyInt(), anyString(), anyString());
        PlugNicAnswer timeout = provisioner.plugInstanceNic("External:guid", "test-extension", "test-extension.sh",
                new PlugNicCommand(nic, "i-2-1-VM", VirtualMachine.Type.User));
        assertFalse(timeout.getResult());
        assertTrue(timeout.getDetails().contains("NIC_OUTCOME_UNKNOWN"));
        when(userVm.getHostId()).thenReturn(10L);
        assertFalse(provisioner.plugInstanceNic("External:guid", "test-extension", "test-extension.sh",
                new PlugNicCommand(nic, "i-2-1-VM", VirtualMachine.Type.User)).getResult());
    }

    @Test
    public void nicChangeRefusesAnExtensionWithoutCapability() {
        mockInstanceOnHost("i-2-1-VM");
        when(extensionHelper.getExtensionForCluster(anyLong())).thenReturn(null);
        UnPlugNicAnswer answer = provisioner.unplugInstanceNic("External:guid", "test-extension", "test-extension.sh",
                new UnPlugNicCommand(mock(NicTO.class), "i-2-1-VM"));
        assertFalse(answer.getResult());
        org.mockito.Mockito.verify(provisioner, org.mockito.Mockito.never())
                .executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());
    }

    private com.cloud.agent.api.VMSnapshotTO snapshotTarget(com.cloud.vm.snapshot.VMSnapshot.Type type) {
        return new com.cloud.agent.api.VMSnapshotTO(31L, "i-2-1-VM_VS_20261115031522", type, null, "before the upgrade", false, null, true);
    }

    private org.mockito.ArgumentCaptor<Map> snapshotReadyInstance(VirtualMachine.State state, String action, Pair<Boolean, String> scriptResult) {
        UserVmVO userVm = mockInstanceOnHost("i-2-1-VM");
        when(userVm.getId()).thenReturn(7L);
        when(userVm.getState()).thenReturn(state);
        when(hostDao.findByGuid("External:guid").getClusterId()).thenReturn(3L);
        doReturn(mock(VirtualMachineTO.class)).when(provisioner).getVirtualMachineTO(userVm);
        Extension extension = mock(Extension.class);
        when(extension.getId()).thenReturn(4L);
        when(extensionHelper.getExtensionForCluster(3L)).thenReturn(extension);
        when(extensionHelper.isInstanceSnapshotSupported(4L)).thenReturn(true);
        provisioner.instanceLock = mock(org.apache.cloudstack.hypervisor.external.storage.ExternalInstanceLock.class);
        when(provisioner.instanceLock.hold(eq(7L), anyInt(), any())).thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(2)).get());
        org.mockito.ArgumentCaptor<Map> payload = org.mockito.ArgumentCaptor.forClass(Map.class);
        doReturn(scriptResult).when(provisioner).executeExternalCommand(
                eq("test-extension"), eq(action), payload.capture(), anyInt(), anyString(), anyString());
        return payload;
    }

    @Test
    public void snapshotCommandsNameTheSnapshotAndAreAnsweredWithTheirOwnType() {
        java.util.List<org.apache.cloudstack.storage.to.VolumeObjectTO> volumes = List.of(mock(org.apache.cloudstack.storage.to.VolumeObjectTO.class));
        com.cloud.vm.snapshot.VMSnapshotVO record = mock(com.cloud.vm.snapshot.VMSnapshotVO.class);
        when(record.getDisplayName()).thenReturn("pre-upgrade");
        provisioner.vmSnapshotDao = mock(com.cloud.vm.snapshot.dao.VMSnapshotDao.class);
        when(provisioner.vmSnapshotDao.findById(31L)).thenReturn(record);

        org.mockito.ArgumentCaptor<Map> payload = snapshotReadyInstance(VirtualMachine.State.Running, "createsnapshot", new Pair<>(true, "{\"status\":\"success\"}"));
        com.cloud.agent.api.CreateVMSnapshotCommand create = new com.cloud.agent.api.CreateVMSnapshotCommand("i-2-1-VM", "vm-uuid",
                snapshotTarget(com.cloud.vm.snapshot.VMSnapshot.Type.DiskAndMemory), volumes, "Other");
        Answer answer = provisioner.changeInstanceSnapshot("External:guid", "test-extension", "test-extension.sh", create);
        assertTrue(answer.getResult());
        assertEquals(volumes, ((com.cloud.agent.api.CreateVMSnapshotAnswer) answer).getVolumeTOs());
        Map parameters = (Map) payload.getValue().get("parameters");
        assertEquals("i-2-1-VM_VS_20261115031522", parameters.get("snap_name"));
        assertEquals("true", parameters.get("snap_save_memory"));
        assertEquals("pre-upgrade: before the upgrade", parameters.get("snap_description"));

        payload = snapshotReadyInstance(VirtualMachine.State.Stopped, "revertsnapshot", new Pair<>(true, "{\"status\":\"success\"}"));
        answer = provisioner.changeInstanceSnapshot("External:guid", "test-extension", "test-extension.sh", new com.cloud.agent.api.RevertToVMSnapshotCommand(
                "i-2-1-VM", "vm-uuid", snapshotTarget(com.cloud.vm.snapshot.VMSnapshot.Type.Disk), volumes, "Other"));
        assertTrue(answer.getResult());
        assertEquals(VirtualMachine.PowerState.PowerOff, ((com.cloud.agent.api.RevertToVMSnapshotAnswer) answer).getVmState());
        assertEquals("false", ((Map) payload.getValue().get("parameters")).get("snap_save_memory"));

        snapshotReadyInstance(VirtualMachine.State.Stopped, "deletesnapshot", new Pair<>(true, "{\"status\":\"success\"}"));
        answer = provisioner.changeInstanceSnapshot("External:guid", "test-extension", "test-extension.sh", new com.cloud.agent.api.DeleteVMSnapshotCommand(
                "i-2-1-VM", snapshotTarget(com.cloud.vm.snapshot.VMSnapshot.Type.Disk), volumes, "Other"));
        assertTrue(answer.getResult());
        assertEquals(volumes, ((com.cloud.agent.api.DeleteVMSnapshotAnswer) answer).getVolumeTOs());
    }

    @Test
    public void aSnapshotFailureCarriesTheExtensionsReasonInAnAnswerOfTheSameType() {
        snapshotReadyInstance(VirtualMachine.State.Stopped, "revertsnapshot",
                new Pair<>(false, "{\"status\":\"error\",\"error\":\"The instance has no snapshot of that name\"}"));
        com.cloud.agent.api.RevertToVMSnapshotCommand revert = new com.cloud.agent.api.RevertToVMSnapshotCommand(
                "i-2-1-VM", "vm-uuid", snapshotTarget(com.cloud.vm.snapshot.VMSnapshot.Type.Disk), List.of(), "Other");
        Answer answer = provisioner.changeInstanceSnapshot("External:guid", "test-extension", "test-extension.sh", revert);
        assertTrue(answer instanceof com.cloud.agent.api.RevertToVMSnapshotAnswer);
        assertFalse(answer.getResult());
        assertEquals("The instance has no snapshot of that name", answer.getDetails());

        when(provisioner.instanceLock.hold(eq(7L), anyInt(), any())).thenThrow(new com.cloud.exception.InvalidParameterValueException("busy"));
        answer = provisioner.changeInstanceSnapshot("External:guid", "test-extension", "test-extension.sh", revert);
        assertFalse(answer.getResult());
        assertEquals("busy", answer.getDetails());
    }

    @Test
    public void aSnapshotIsRefusedWithoutTheCapabilityOrAStableInstance() {
        snapshotReadyInstance(VirtualMachine.State.Running, "createsnapshot", new Pair<>(true, "{}"));
        com.cloud.agent.api.CreateVMSnapshotCommand create = new com.cloud.agent.api.CreateVMSnapshotCommand("i-2-1-VM", "vm-uuid",
                snapshotTarget(com.cloud.vm.snapshot.VMSnapshot.Type.Disk), List.of(), "Other");
        when(extensionHelper.isInstanceSnapshotSupported(4L)).thenReturn(false);
        Answer answer = provisioner.changeInstanceSnapshot("External:guid", "test-extension", "test-extension.sh", create);
        assertTrue(answer instanceof com.cloud.agent.api.CreateVMSnapshotAnswer);
        assertFalse(answer.getResult());

        when(extensionHelper.isInstanceSnapshotSupported(4L)).thenReturn(true);
        when(userVmDao.findById(7L).getState()).thenReturn(VirtualMachine.State.Migrating);
        assertFalse(provisioner.changeInstanceSnapshot("External:guid", "test-extension", "test-extension.sh", create).getResult());
        verify(provisioner, never()).executeExternalCommand(anyString(), anyString(), anyMap(), anyInt(), anyString(), anyString());
    }

    private Answer getIpAddressWithScriptResult(Pair<Boolean, String> scriptResult) {
        UserVmVO userVm = mockInstanceOnHost("i-2-1-VM");
        VirtualMachineTO vmTO = mock(VirtualMachineTO.class);
        doReturn(vmTO).when(provisioner).getVirtualMachineTO(userVm);
        doReturn(scriptResult).when(provisioner)
                .executeExternalCommand(eq("test-extension"), eq("getipaddress"), anyMap(), anyInt(), anyString(), anyString());
        return provisioner.getInstanceIpAddress("External:guid", "test-extension", "test-extension.sh",
                new GetVmIpAddressCommand("i-2-1-VM", "10.0.0.0/24", false, "02:00:00:00:00:01"));
    }

    @Test
    public void getInstanceIpAddressReturnsTheAddressFromTheExternalSystem() {
        Answer answer = getIpAddressWithScriptResult(
                new Pair<>(true, "{\"status\":\"success\",\"ip_address\":\"10.0.0.5\"}"));
        assertTrue(answer.getResult());
        assertEquals("10.0.0.5", answer.getDetails());
    }

    @Test
    public void getInstanceIpAddressSucceedsWithNoAddressWhenTheInstanceHasNone() {
        Answer answer = getIpAddressWithScriptResult(new Pair<>(true, "{\"status\":\"success\",\"ip_address\":\"\"}"));
        assertTrue(answer.getResult());
        assertNull(answer.getDetails());
    }

    @Test
    public void getInstanceIpAddressFailsWhenTheExternalSystemFails() {
        Answer answer = getIpAddressWithScriptResult(new Pair<>(false, "guest agent is not running"));
        assertFalse(answer.getResult());
    }

    @Test
    public void getInstanceIpAddressFailsOnAnInvalidAddress() {
        Answer answer = getIpAddressWithScriptResult(
                new Pair<>(true, "{\"status\":\"success\",\"ip_address\":\"not-an-ip\"}"));
        assertFalse(answer.getResult());
    }

    @Test
    public void hostHealthAnswerParsing() {
        assertEquals("up", ExternalPathPayloadProvisioner.parseHostHealth(new Pair<>(true, "{\"status\":\"success\",\"health\":\"up\"}\n")));
        assertEquals("down", ExternalPathPayloadProvisioner.parseHostHealth(new Pair<>(true, "{\"status\":\"success\",\"health\":\"down\"}")));
        assertEquals("unknown", ExternalPathPayloadProvisioner.parseHostHealth(new Pair<>(false, "{\"status\":\"success\",\"health\":\"up\"}")));
        assertEquals("unknown", ExternalPathPayloadProvisioner.parseHostHealth(new Pair<>(true, "{\"status\":\"success\",\"health\":\"maybe\"}")));
        assertEquals("unknown", ExternalPathPayloadProvisioner.parseHostHealth(new Pair<>(true, "not json")));
    }

    @Test
    public void guestAgentActionsMapToTheLeaseFreeNativeOperation() {
        for (String action : new String[] {"guestping", "guestfilewrite", "guestexec"}) {
            assertEquals(action, "", ExternalPathPayloadProvisioner.nativeOperation(action));
        }
        try {
            ExternalPathPayloadProvisioner.nativeOperation("guestshell");
            org.junit.Assert.fail("an unknown guest action must not map");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("guestshell"));
        }
    }

    @Test
    public void guestAgentActionPayloadsAreDeletedAtOnce() {
        for (String action : new String[] {"guestping", "guestfilewrite", "guestexec"}) {
            try (MockedStatic<FileUtil> fileUtilMock = Mockito.mockStatic(FileUtil.class)) {
                provisioner.deleteExtensionPayloadFile("Proxmox", action, "/tmp/p-" + action + ".json");
                fileUtilMock.verify(() -> FileUtil.deletePath("/tmp/p-" + action + ".json"));
            }
        }
    }
}
