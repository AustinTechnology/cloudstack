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
package org.apache.cloudstack.licensing.core;

import static org.junit.Assert.assertEquals;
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
import com.cloud.user.AccountManager;
import com.cloud.user.dao.UserDao;
import com.cloud.vm.dao.VMInstanceDao;

/** Loads the module's Spring context with the CloudStack services it injects replaced by mocks: the bean graph, the SPI defaults and the command registration, without a database. */
public class SpringWiringTest {

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        new XmlBeanDefinitionReader(ctx).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/licensing/spring-licensing-core-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(VMInstanceDao.class, () -> mock(VMInstanceDao.class));
        ctx.registerBean(UserDao.class, () -> mock(UserDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void contextWiresAndUsesNeutralDefaultsWithoutLanes() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            LicensingProviders providers = ctx.getBean(LicensingProviders.class);
            assertTrue(providers.usingDefaultOs() && providers.usingDefaultHostCores() && providers.usingDefaultUserCounts());
            assertTrue(!providers.hostCores(1, java.time.LocalDate.now()).isPresent());
            assertTrue(!providers.userCount(1, "rds.sal", java.time.LocalDate.now()).isPresent());
            assertTrue(providers.frozenPeriodFor(java.time.LocalDate.now()) == null);
            assertNotNull(ctx.getBean(LicensingManagerImpl.class));
            assertEquals(3, LicensingConfig.all().length);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void commandsAreRegisteredOnceAndNamedForTheApidocCategory() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            List<Class<?>> cmds = ctx.getBean(LicensingManagerImpl.class).getCommands();
            assertEquals(11, cmds.size());
            Set<String> names = new HashSet<>();
            Set<String> customer = new HashSet<>(Arrays.asList("listSplaAssignments", "listSplaUsage"));
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
                // tools/apidoc/gen_toc.py categorises every command by the case-sensitive substring Spla
                assertTrue(a.name() + " must contain Spla", a.name().contains("Spla"));
                if (customer.contains(a.name())) {
                    assertEquals(new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), new HashSet<>(Arrays.asList(a.authorized())));
                } else {
                    assertEquals(a.name() + " is admin only", Arrays.asList(RoleType.Admin), Arrays.asList(a.authorized()));
                }
            }
        } finally {
            ctx.close();
        }
    }
}
