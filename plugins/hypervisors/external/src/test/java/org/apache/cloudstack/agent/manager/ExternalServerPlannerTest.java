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

package org.apache.cloudstack.agent.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.extension.Extension;
import org.apache.cloudstack.extension.ExtensionResourceMap;
import org.apache.cloudstack.framework.extensions.dao.ExtensionDao;
import org.apache.cloudstack.framework.extensions.dao.ExtensionResourceMapDao;
import org.apache.cloudstack.framework.extensions.vo.ExtensionVO;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import com.cloud.cpu.CPU;
import com.cloud.dc.dao.ClusterDao;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.dc.dao.HostPodDao;
import com.cloud.deploy.DataCenterDeployment;
import com.cloud.deploy.DeployDestination;
import com.cloud.deploy.DeploymentPlanner.ExcludeList;
import com.cloud.host.Host;
import com.cloud.host.HostVO;
import com.cloud.host.dao.HostDao;
import com.cloud.hypervisor.Hypervisor.HypervisorType;
import com.cloud.offering.ServiceOffering;
import com.cloud.resource.ResourceManager;
import com.cloud.template.VirtualMachineTemplate;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.VirtualMachineProfile;

@RunWith(MockitoJUnitRunner.class)
public class ExternalServerPlannerTest {

    private static final long ZONE = 1L;
    private static final long POD = 2L;
    private static final long EXTENSION = 3L;
    private static final long CLUSTER_A = 10L;
    private static final long CLUSTER_B = 20L;

    @Mock
    DataCenterDao dcDao;
    @Mock
    HostPodDao podDao;
    @Mock
    ClusterDao clusterDao;
    @Mock
    HostDao hostDao;
    @Mock
    ResourceManager resourceMgr;
    @Mock
    ExtensionDao extensionDao;
    @Mock
    ExtensionResourceMapDao extensionResourceMapDao;

    @InjectMocks
    ExternalServerPlanner planner;

    @Mock
    VirtualMachineProfile vmProfile;
    @Mock
    VirtualMachine vm;

    private HostVO hostA1;
    private HostVO hostA2;
    private HostVO hostB1;

    private HostVO host(long id, long clusterId) {
        HostVO host = mock(HostVO.class);
        lenient().when(host.getId()).thenReturn(id);
        lenient().when(host.getClusterId()).thenReturn(clusterId);
        lenient().when(host.getPodId()).thenReturn(POD);
        lenient().when(host.getDataCenterId()).thenReturn(ZONE);
        lenient().when(hostDao.findById(id)).thenReturn(host);
        return host;
    }

    @Before
    public void setUp() {
        VirtualMachineTemplate template = mock(VirtualMachineTemplate.class);
        lenient().when(template.getExtensionId()).thenReturn(EXTENSION);
        lenient().when(template.getArch()).thenReturn(CPU.CPUArch.amd64);
        ServiceOffering offering = mock(ServiceOffering.class);
        ExtensionVO extension = mock(ExtensionVO.class);
        lenient().when(extension.getState()).thenReturn(Extension.State.Enabled);
        lenient().when(extension.isPathReady()).thenReturn(true);
        lenient().when(extensionDao.findById(EXTENSION)).thenReturn(extension);

        lenient().when(vmProfile.getVirtualMachine()).thenReturn(vm);
        lenient().when(vmProfile.getServiceOffering()).thenReturn(offering);
        lenient().when(vmProfile.getTemplate()).thenReturn(template);
        lenient().when(vm.getDataCenterId()).thenReturn(ZONE);

        lenient().when(clusterDao.listEnabledClusterIdsByZoneHypervisorArch(ZONE, HypervisorType.External, CPU.CPUArch.amd64))
                .thenAnswer(invocation -> new ArrayList<>(List.of(CLUSTER_A, CLUSTER_B)));
        lenient().when(extensionResourceMapDao.listResourceIdsByExtensionIdAndType(EXTENSION, ExtensionResourceMap.ResourceType.Cluster))
                .thenReturn(List.of(CLUSTER_A, CLUSTER_B));

        hostA1 = host(101L, CLUSTER_A);
        hostA2 = host(102L, CLUSTER_A);
        hostB1 = host(201L, CLUSTER_B);
        lenient().when(resourceMgr.listAllUpAndEnabledHosts(eq(Host.Type.Routing), eq(CLUSTER_A), isNull(), anyLong()))
                .thenAnswer(invocation -> new ArrayList<>(List.of(hostA1, hostA2)));
        lenient().when(resourceMgr.listAllUpAndEnabledHosts(eq(Host.Type.Routing), eq(CLUSTER_B), isNull(), anyLong()))
                .thenAnswer(invocation -> new ArrayList<>(List.of(hostB1)));
    }

    private DeployDestination plan(ExcludeList avoid) throws Exception {
        return planner.plan(vmProfile, new DataCenterDeployment(ZONE), avoid);
    }

    @Test
    public void lastHostIsUsedWhenNotAvoided() throws Exception {
        lenient().when(vm.getLastHostId()).thenReturn(101L);
        DeployDestination dest = plan(new ExcludeList());
        assertEquals(hostA1, dest.getHost());
    }

    @Test
    public void avoidedLastHostMovesOnlyWithinItsCluster() throws Exception {
        lenient().when(vm.getLastHostId()).thenReturn(101L);
        ExcludeList avoid = new ExcludeList();
        avoid.addHost(hostA1.getId());
        for (int i = 0; i < 10; i++) {
            DeployDestination dest = plan(avoid);
            assertNotNull(dest);
            assertEquals(hostA2, dest.getHost());
        }
    }

    @Test
    public void avoidedClusterOfLastHostLeavesNoDestination() throws Exception {
        lenient().when(vm.getLastHostId()).thenReturn(101L);
        ExcludeList avoid = new ExcludeList();
        avoid.addCluster(CLUSTER_A);
        assertNull(plan(avoid));
    }

    @Test
    public void newInstanceSkipsAvoidedCluster() throws Exception {
        ExcludeList avoid = new ExcludeList();
        avoid.addCluster(CLUSTER_A);
        for (int i = 0; i < 10; i++) {
            assertEquals(hostB1, plan(avoid).getHost());
        }
    }

    @Test
    public void newInstanceSkipsAvoidedHosts() throws Exception {
        ExcludeList avoid = new ExcludeList();
        avoid.addHost(hostA1.getId());
        avoid.addCluster(CLUSTER_B);
        for (int i = 0; i < 10; i++) {
            assertEquals(hostA2, plan(avoid).getHost());
        }
    }

    @Test
    public void newInstanceSkipsAvoidedPod() throws Exception {
        ExcludeList avoid = new ExcludeList();
        avoid.addPod(POD);
        assertNull(plan(avoid));
    }
}
