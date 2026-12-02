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
package org.apache.cloudstack.storage.sharedfs.smb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.extensions.manager.ExtensionsManager;
import org.apache.cloudstack.storage.sharedfs.SharedFSService;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredStateContributor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.health.FileSharesHealthManager;
import org.apache.cloudstack.storage.sharedfs.smb.health.HealthContributor;
import org.apache.cloudstack.storage.sharedfs.smb.health.ShareSnapshotGauges;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.network.dao.NetworkDao;
import com.cloud.resource.ResourceManager;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.storage.VolumeApiService;
import com.cloud.storage.dao.DiskOfferingDao;
import com.cloud.storage.dao.LaunchPermissionDao;
import com.cloud.storage.dao.VMTemplateDao;
import com.cloud.storage.dao.VolumeDao;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.PluggableService;
import com.cloud.vm.UserVmManager;
import com.cloud.vm.VirtualMachineManager;
import com.cloud.vm.dao.NicDao;
import com.cloud.vm.dao.UserVmDao;
import com.cloud.vm.dao.VMInstanceDao;

/** The merged module: every lane context loaded together, as the management server does (integration card). */
public class FileSharesIntegrationWiringTest {
    private static final String DIR = "META-INF/cloudstack/sharedfs-provider-smb/";
    private static final String[] CONTEXTS = {"context", "agentchannel-context", "identity-context", "shares-context", "snapshots-context", "health-context",
        "samba-context", "integration-context"};

    @Test
    public void everyLaneWiresTogetherWithEighteenFileSharesCommands() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        for (Class<?> c : List.of(AccountManager.class, DomainDao.class, DataCenterDao.class, NetworkDao.class, ServiceOfferingDao.class, DiskOfferingDao.class,
                VMTemplateDao.class, VolumeDao.class, SharedFSDao.class, AlertManager.class, ResourceManager.class, VirtualMachineManager.class, VolumeApiService.class,
                UserVmManager.class, UserVmDao.class, NicDao.class, LaunchPermissionDao.class, SharedFSService.class, ExtensionsManager.class, VMInstanceDao.class)) {
            ctx.getBeanFactory().registerSingleton(c.getSimpleName(), mock(c));
        }
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        for (String c : CONTEXTS) {
            reader.loadBeanDefinitions(new ClassPathResource(DIR + "spring-sharedfs-provider-smb-" + c + ".xml"));
        }
        ctx.refresh();
        try {
            Set<String> names = new TreeSet<>();
            for (PluggableService s : ctx.getBeansOfType(PluggableService.class).values()) {
                for (Class<?> c : s.getCommands()) {
                    String name = c.getAnnotation(APICommand.class).name();
                    assertTrue(name, name.contains("FileServer") || name.contains("FileShare"));
                    assertTrue("duplicate " + name, names.add(name));
                }
            }
            assertEquals(names.toString(), 18, names.size());

            FileServerAgent agent = ctx.getBean(FileServerAgent.class);
            assertTrue(agent.channelAvailable());
            assertNotNull(agent.flavor("samba"));
            @SuppressWarnings("unchecked")
            List<DesiredStateContributor> sections = (List<DesiredStateContributor>) ReflectionTestUtils.getField(agent, "contributors");
            assertEquals(3, sections.size());

            @SuppressWarnings("unchecked")
            List<HealthContributor> health = (List<HealthContributor>) ReflectionTestUtils.getField(ctx.getBean(FileSharesHealthManager.class), "contributors");
            assertTrue(health.stream().anyMatch(h -> h instanceof ShareSnapshotGauges));
        } finally {
            ctx.close();
        }
    }
}
