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
package org.apache.cloudstack.licensing.billing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Arrays;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistryImpl;
import org.apache.cloudstack.licensing.core.SchemaInstaller;
import org.apache.cloudstack.licensing.spi.FrozenPeriods;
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

/** The module context with the billing lane's beans: wiring, registration with HaloPSA's registry (present or not), the one command, the schema file. */
public class BillingSpringWiringTest {

    private static GenericApplicationContext context(boolean withRegistry) {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/licensing/spring-licensing-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/licensing/spring-licensing-billing-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(VMInstanceDao.class, () -> mock(VMInstanceDao.class));
        ctx.registerBean(UserDao.class, () -> mock(UserDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        if (withRegistry) {
            ctx.registerBean("haloBillingMeterRegistry", BillingMeterRegistryImpl.class);
        }
        return ctx;
    }

    @Test
    public void startRegistersTheMeterSourceWhenHaloPsaIsLoaded() {
        GenericApplicationContext ctx = context(true);
        ctx.refresh();
        try {
            ctx.getBean(BillingManagerImpl.class).start();
            BillingMeterRegistry reg = ctx.getBean(BillingMeterRegistry.class);
            assertEquals(1, reg.sources().size());
            assertEquals("licensing", reg.sources().iterator().next().key());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void loadsAndStartsWithoutHaloPsa() {
        GenericApplicationContext ctx = context(false);
        ctx.refresh();
        try {
            assertTrue(ctx.getBean(BillingManagerImpl.class).start());
            assertTrue("the billing lane implements no FrozenPeriods", ctx.getBeansOfType(FrozenPeriods.class).isEmpty());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void oneAdminOnlyCommandNamedForTheApidocCategory() {
        GenericApplicationContext ctx = context(false);
        ctx.refresh();
        try {
            java.util.List<Class<?>> cmds = ctx.getBean(BillingManagerImpl.class).getCommands();
            assertEquals(1, cmds.size());
            APICommand a = cmds.get(0).getAnnotation(APICommand.class);
            assertNotNull(a);
            assertEquals("listSplaBillSnapshots", a.name());
            assertEquals(Arrays.asList(RoleType.Admin), Arrays.asList(a.authorized()));
            assertEquals(2, BillingConfig.all().length);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void snapshotTableHasTheColumnsTheReportLaneReads() {
        String sql = String.join("\n", SchemaInstaller.statements(SchemaInstaller.readResource(SchemaInstaller.resourceOf("billing"))));
        assertTrue(sql.contains("`cloud`.`spla_bill_snapshot`"));
        for (String col : new String[] {"period_key", "meter_key", "state", "snapshot_key", "domain_id", "quantity", "run_uuid"}) {
            assertTrue(col, sql.contains("`" + col + "`"));
        }
        assertEquals(1, SchemaInstaller.statements(SchemaInstaller.readResource(SchemaInstaller.resourceOf("billing"))).size());
    }
}
