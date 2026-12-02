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
package org.apache.cloudstack.licensing.windows;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.licensing.spi.LicensingProviders;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.host.dao.HostDao;
import com.cloud.user.AccountManager;
import com.cloud.user.dao.UserDao;
import com.cloud.vm.dao.VMInstanceDao;

/** Core and windows contexts together, CloudStack services mocked: the lane's providers replace the neutral defaults and its four commands are registered. */
public class WindowsWiringTest {

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/licensing/spring-licensing-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/licensing/spring-licensing-windows-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(VMInstanceDao.class, () -> mock(VMInstanceDao.class));
        ctx.registerBean(UserDao.class, () -> mock(UserDao.class));
        ctx.registerBean(HostDao.class, () -> mock(HostDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void laneProvidersReplaceTheNeutralDefaults() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            LicensingProviders providers = ctx.getBean(LicensingProviders.class);
            assertFalse(providers.usingDefaultOs());
            assertFalse(providers.usingDefaultHostCores());
            assertTrue("user counts still belong to the directory lane", providers.usingDefaultUserCounts());
            assertTrue(providers.os() instanceof WindowsOsClassProvider);
            assertNotNull(ctx.getBean(LicensingWindowsManagerImpl.class));
            assertEquals(1, WindowsConfig.all().length);
            assertEquals("licensing.alert.unknown.os", WindowsConfig.all()[0].key());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void fourCommandsAreRegisteredAndNamedSpla() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            List<Class<?>> cmds = ctx.getBean(LicensingWindowsManagerImpl.class).getCommands();
            assertEquals(4, cmds.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue(a.name().contains("Spla"));
                names.add(a.name());
                boolean customerRead = a.name().equals("listSplaVms");
                List<RoleType> want = customerRead ? Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User) : Arrays.asList(RoleType.Admin);
                assertEquals(a.name(), new HashSet<>(want), new HashSet<>(Arrays.asList(a.authorized())));
            }
            assertEquals(new HashSet<>(Arrays.asList("listSplaVms", "updateSplaVmClass", "listSplaHosts", "updateSplaHost")), names);
        } finally {
            ctx.close();
        }
    }
}
