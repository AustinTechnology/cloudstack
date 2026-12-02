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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.List;

import org.apache.cloudstack.storage.sharedfs.SharedFSService;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredStateContributor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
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
import com.cloud.vm.UserVmManager;
import com.cloud.vm.VirtualMachineManager;
import com.cloud.vm.dao.NicDao;
import com.cloud.vm.dao.UserVmDao;

/** Loads the core context together with the identity context, with the CloudStack beans as mocks, so a bean-graph or @Inject mistake shows without a database. */
public class IdentitySpringWiringTest {
    @Test
    public void theIdentityContextLoadsNextToCoreAndTheContributorReachesTheAgent() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        for (Class<?> c : List.of(AccountManager.class, DomainDao.class, DataCenterDao.class, NetworkDao.class, ServiceOfferingDao.class, DiskOfferingDao.class,
                VMTemplateDao.class, VolumeDao.class, SharedFSDao.class, AlertManager.class, ResourceManager.class, VirtualMachineManager.class, VolumeApiService.class,
                UserVmManager.class, UserVmDao.class, NicDao.class, LaunchPermissionDao.class, SharedFSService.class,
                org.apache.cloudstack.framework.extensions.manager.ExtensionsManager.class)) {
            ctx.getBeanFactory().registerSingleton(c.getSimpleName(), mock(c));
        }
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/sharedfs-provider-smb/spring-sharedfs-provider-smb-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/sharedfs-provider-smb/spring-sharedfs-provider-smb-identity-context.xml"));
        ctx.refresh();
        try {
            DirectoryServiceImpl service = ctx.getBean(DirectoryServiceImpl.class);
            assertEquals(3, service.getCommands().size());
            assertNotNull(ctx.getBean(DirectoryStore.class));
            assertNotNull(ctx.getBean(DirectoryAgentCommands.class));
            @SuppressWarnings("unchecked")
            List<DesiredStateContributor> contributors = (List<DesiredStateContributor>) ReflectionTestUtils.getField(ctx.getBean(FileServerAgent.class), "contributors");
            assertTrue("the agent must find the directory contributor by type", contributors.stream().anyMatch(c -> c instanceof DirectoryDesiredStateContributor));
        } finally {
            ctx.close();
        }
    }
}
