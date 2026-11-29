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
package org.apache.cloudstack.halopsa.assets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.backup.dao.BackupOfferingDao;
import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
import org.apache.cloudstack.framework.messagebus.MessageBus;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.ClusterDao;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.domain.dao.DomainDetailsDao;
import com.cloud.host.dao.HostDao;
import com.cloud.network.dao.IPAddressDao;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.storage.dao.DiskOfferingDao;
import com.cloud.storage.dao.GuestOSDao;
import com.cloud.storage.dao.VMTemplateDao;
import com.cloud.storage.dao.VolumeDao;
import com.cloud.user.AccountManager;
import com.cloud.user.dao.AccountDao;
import com.cloud.vm.dao.NicDao;
import com.cloud.vm.dao.UserVmDao;
import com.cloud.vm.dao.VMInstanceDetailsDao;

/** Loads the core and assets Spring contexts with the CloudStack services mocked: bean graph, {@code @Inject} points, SPI replacement and command registration. */
public class AssetsSpringWiringTest {

    @Test
    public void assetsContextWiresOnTopOfCoreAndReplacesTheNoOpAssetLinks() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-assets-context.xml"));
        ctx.registerBean(ConfigurationDao.class, () -> mock(ConfigurationDao.class));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.registerBean(UserVmDao.class, () -> mock(UserVmDao.class));
        ctx.registerBean(VolumeDao.class, () -> mock(VolumeDao.class));
        ctx.registerBean(NicDao.class, () -> mock(NicDao.class));
        ctx.registerBean(IPAddressDao.class, () -> mock(IPAddressDao.class));
        ctx.registerBean(ServiceOfferingDao.class, () -> mock(ServiceOfferingDao.class));
        ctx.registerBean(DiskOfferingDao.class, () -> mock(DiskOfferingDao.class));
        ctx.registerBean(VMTemplateDao.class, () -> mock(VMTemplateDao.class));
        ctx.registerBean(GuestOSDao.class, () -> mock(GuestOSDao.class));
        ctx.registerBean(AccountDao.class, () -> mock(AccountDao.class));
        ctx.registerBean(ClusterDao.class, () -> mock(ClusterDao.class));
        ctx.registerBean(HostDao.class, () -> mock(HostDao.class));
        ctx.registerBean(BackupOfferingDao.class, () -> mock(BackupOfferingDao.class));
        ctx.registerBean(VMInstanceDetailsDao.class, () -> mock(VMInstanceDetailsDao.class));
        ctx.registerBean(MessageBus.class, () -> mock(MessageBus.class));
        ctx.refresh();
        try {
            List<AssetLinks> links = new java.util.ArrayList<>(ctx.getBeansOfType(AssetLinks.class).values());
            assertEquals(2, links.size());
            int real = 0;
            for (AssetLinks l : links) {
                if (!l.isDefault()) {
                    real++;
                }
            }
            assertEquals("exactly one non-default AssetLinks", 1, real);
            assertNotNull(ctx.getBean(AssetWiring.class).engine());
            HaloAssetManagerImpl mgr = ctx.getBean(HaloAssetManagerImpl.class);
            assertEquals("HaloPsaAssets", mgr.getConfigComponentName());
            Set<String> keys = new HashSet<>();
            for (org.apache.cloudstack.framework.config.ConfigKey<?> k : mgr.getConfigKeys()) {
                keys.add(k.key());
            }
            assertTrue(keys.toString(), keys.contains("halopsa.assets.mode") && keys.contains("halopsa.assets.reconcile.interval"));
            assertEquals("off", org.apache.cloudstack.halopsa.assets.HaloAssetManagerImpl.AssetsMode.defaultValue());
            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(7, cmds.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate " + a.name(), names.add(a.name()));
            }
            assertTrue(names.contains("syncHaloAssets") && names.contains("linkHaloAsset"));
            assertFalse("no delete command", names.toString().toLowerCase().contains("delete"));
        } finally {
            ctx.close();
        }
    }
}
