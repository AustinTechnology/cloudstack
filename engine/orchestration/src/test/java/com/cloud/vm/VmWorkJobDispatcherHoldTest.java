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
package com.cloud.vm;

import java.util.Map;

import org.apache.cloudstack.framework.jobs.AsyncJob;
import org.apache.cloudstack.framework.jobs.AsyncJobManager;
import org.apache.cloudstack.jobs.JobInfo;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.hypervisor.Hypervisor.HypervisorType;
import com.cloud.utils.Pair;
import com.cloud.vm.dao.VMInstanceDao;

/** A VM work job that was queued before the hold, or is replayed after a restart, must not run on a held VM. */
public class VmWorkJobDispatcherHoldTest {
    VmWorkJobDispatcher dispatcher = new VmWorkJobDispatcher();
    AsyncJobManager jobs = Mockito.mock(AsyncJobManager.class);
    VMInstanceDao instances = Mockito.mock(VMInstanceDao.class);
    MigrationHoldService holds = Mockito.mock(MigrationHoldService.class);
    VmWorkJobHandler handler = Mockito.mock(VmWorkJobHandler.class);
    AsyncJob job = Mockito.mock(AsyncJob.class);
    VMInstanceVO vm = Mockito.mock(VMInstanceVO.class);

    @Before
    public void setUp() throws Exception {
        ReflectionTestUtils.setField(dispatcher, "_asyncJobMgr", jobs);
        ReflectionTestUtils.setField(dispatcher, "_instanceDao", instances);
        ReflectionTestUtils.setField(dispatcher, "migrationHoldService", holds);
        dispatcher.setHandlers(Map.of("handler", handler));
        VmWorkStop work = new VmWorkStop(1L, 1L, 7L, "handler", false);
        Mockito.when(job.getId()).thenReturn(55L);
        Mockito.when(job.getCmd()).thenReturn(VmWorkStop.class.getName());
        Mockito.when(job.getCmdInfo()).thenReturn(VmWorkSerializer.serialize(work));
        Mockito.when(vm.getId()).thenReturn(7L);
        Mockito.when(vm.getHypervisorType()).thenReturn(HypervisorType.External);
        Mockito.when(instances.findById(7L)).thenReturn(vm);
        Mockito.when(handler.handleVmWorkJob(Mockito.any())).thenReturn(new Pair<>(JobInfo.Status.SUCCEEDED, null));
        Mockito.when(jobs.marshallResultObject(Mockito.any())).thenAnswer(i -> String.valueOf(((Throwable) i.getArgument(0)).getMessage()));
    }

    @Test
    public void queuedWorkOnAHeldVmFailsWithoutRunning() throws Exception {
        Mockito.when(holds.isHeld(7L)).thenReturn(true);

        dispatcher.runJob(job);

        Mockito.verify(handler, Mockito.never()).handleVmWorkJob(Mockito.any());
        ArgumentCaptor<String> result = ArgumentCaptor.forClass(String.class);
        Mockito.verify(jobs).completeAsyncJob(Mockito.eq(55L), Mockito.eq(JobInfo.Status.FAILED), Mockito.eq(0), result.capture());
        org.junit.Assert.assertTrue(result.getValue(), result.getValue().contains("migration hold"));
    }

    @Test
    public void workOnAVmThatIsNotHeldIsNotRefusedByTheHold() throws Exception {
        Mockito.when(holds.isHeld(7L)).thenReturn(false);

        dispatcher.runJob(job);

        // The job goes on past the hold check (this test has no CallContext, so it ends later and elsewhere).
        Mockito.verify(holds).isHeld(7L);
        ArgumentCaptor<String> result = ArgumentCaptor.forClass(String.class);
        Mockito.verify(jobs, Mockito.atMost(1)).completeAsyncJob(Mockito.eq(55L), Mockito.any(JobInfo.Status.class), Mockito.eq(0), result.capture());
        for (String text : result.getAllValues()) {
            org.junit.Assert.assertTrue(text == null || !text.contains("migration hold"));
        }
    }

    @Test
    public void aHoldStoreFailureFailsTheJobRatherThanRunningIt() throws Exception {
        Mockito.when(holds.isHeld(7L)).thenThrow(new com.cloud.utils.exception.CloudRuntimeException("db down"));

        dispatcher.runJob(job);

        Mockito.verify(handler, Mockito.never()).handleVmWorkJob(Mockito.any());
        Mockito.verify(jobs).completeAsyncJob(Mockito.eq(55L), Mockito.eq(JobInfo.Status.FAILED), Mockito.eq(0), Mockito.any());
    }
}
