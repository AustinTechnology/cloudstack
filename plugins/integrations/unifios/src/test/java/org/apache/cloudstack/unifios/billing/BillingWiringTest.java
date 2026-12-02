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
package org.apache.cloudstack.unifios.billing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.List;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistryImpl;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.unifios.api.command.admin.ListUniFiOSBillingUsageCmd;
import org.apache.cloudstack.unifios.core.ControllerHistory;
import org.apache.cloudstack.unifios.core.UniFiOSService;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.kubernetes.cluster.dao.KubernetesClusterDao;
import com.cloud.kubernetes.cluster.dao.KubernetesClusterDetailsDao;
import com.cloud.network.rules.RulesService;
import com.cloud.network.rules.dao.PortForwardingRulesDao;
import com.cloud.server.TaggedResourceService;
import com.cloud.user.AccountManager;

/** The meter source in the module's real Spring context and the HaloPSA registry (the one the core context declares). */
public class BillingWiringTest {

    private static GenericApplicationContext context(boolean withRegistry) {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        new XmlBeanDefinitionReader(ctx).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/unifios/spring-unifios-context.xml"));
        if (withRegistry) {
            ctx.registerBean(BillingMeterRegistry.class, BillingMeterRegistryImpl::new);
        }
        // Everything the core beans inject, as the core wiring test does
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(PortForwardingRulesDao.class, () -> mock(PortForwardingRulesDao.class));
        ctx.registerBean(RulesService.class, () -> mock(RulesService.class));
        ctx.registerBean(TaggedResourceService.class, () -> mock(TaggedResourceService.class));
        ctx.registerBean(KubernetesClusterDao.class, () -> mock(KubernetesClusterDao.class));
        ctx.registerBean(KubernetesClusterDetailsDao.class, () -> mock(KubernetesClusterDetailsDao.class));
        ctx.refresh();
        return ctx;
    }

    @Test
    public void startRegistersTheMeterSourceWithTheRegistry() {
        GenericApplicationContext ctx = context(true);
        try {
            BillingMeterRegistry registry = ctx.getBean(BillingMeterRegistry.class);
            assertTrue(registry.sources().isEmpty());
            assertTrue(ctx.getBean(UniFiOSBillingManagerImpl.class).start());
            assertEquals(1, registry.sources().size());
            BillingMeterSource s = registry.sources().iterator().next();
            assertEquals("unifios", s.key());
            assertSame(ctx.getBean(UniFiOSMeterSource.class), s);
            assertNotNull(ctx.getBean(ControllerHistory.class));
            // a second start replaces, never duplicates
            ctx.getBean(UniFiOSBillingManagerImpl.class).start();
            assertEquals(1, registry.sources().size());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void withoutTheRegistryStartOnlyWarns() {
        GenericApplicationContext ctx = context(false);
        try {
            assertTrue(ctx.getBean(UniFiOSBillingManagerImpl.class).start());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void commandNineteenIsAloneInTheBillingServiceAndTheCoreStaysAtEighteen() {
        GenericApplicationContext ctx = context(false);
        try {
            List<Class<?>> mine = ctx.getBean(UniFiOSBillingService.class).getCommands();
            assertEquals(1, mine.size());
            assertEquals(ListUniFiOSBillingUsageCmd.class, mine.get(0));
            APICommand a = mine.get(0).getAnnotation(APICommand.class);
            assertEquals("listUniFiOSBillingUsage", a.name());
            assertEquals(1, a.authorized().length);
            assertEquals("Admin", a.authorized()[0].name());
            assertTrue(BaseCmd.class.isAssignableFrom(mine.get(0)));
            assertEquals(18, ctx.getBean(UniFiOSService.class).getCommands().size());
            for (Field f : mine.get(0).getDeclaredFields()) {
                Parameter p = f.getAnnotation(Parameter.class);
                if (p != null && p.type() == BaseCmd.CommandType.STRING) {
                    assertTrue(p.name(), p.length() > 0 && p.length() <= 10);
                }
            }
        } finally {
            ctx.close();
        }
    }

    @Test
    public void theCommandReadsMonthsAndRanges() {
        ListUniFiOSBillingUsageCmd c = new ListUniFiOSBillingUsageCmd();
        set(c, "period", "2026-11");
        assertEquals(LocalDate.of(2026, 11, 1), c.range()[0]);
        assertEquals(LocalDate.of(2026, 12, 1), c.range()[1]);
        set(c, "period", "2026-12");
        assertEquals(LocalDate.of(2027, 1, 1), c.range()[1]);
        set(c, "startDate", "2026-11-10");
        set(c, "endDate", "2026-11-20");
        assertEquals(LocalDate.of(2026, 11, 20), c.range()[1]);
        set(c, "endDate", "2026-11-10");
        try {
            c.range();
            assertFalse("empty range", true);
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage().contains("after"));
        }
        set(c, "startDate", null);
        set(c, "endDate", null);
        set(c, "period", "nov");
        try {
            c.range();
            assertFalse("bad month", true);
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage().contains("period"));
        }
    }

    private static void set(Object o, String field, String v) {
        try {
            Field f = o.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.set(o, v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
