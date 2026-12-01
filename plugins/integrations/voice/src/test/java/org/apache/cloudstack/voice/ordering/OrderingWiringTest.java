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
package org.apache.cloudstack.voice.ordering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.carrier.Capability;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.core.VoiceCoreManagerImpl;
import org.apache.cloudstack.voice.spi.JobRefresher;
import org.apache.cloudstack.voice.spi.ResourceOwnerResolver;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.domain.dao.DomainDetailsDao;
import com.cloud.user.AccountManager;

/** The ordering context on top of core's: the bean graph, the nine commands and their roles, the facets and the History/Jobs hooks. */
public class OrderingWiringTest {
    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader r = new XmlBeanDefinitionReader(ctx);
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-core-context.xml"));
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-ordering-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void theLaneWiresAdvertisesItsFacetsAndRegistersItsCommands() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            Set<Capability> caps = ctx.getBean(VoiceCarrierDriver.class).capabilities();
            assertTrue(caps.contains(Capability.ORDER_GEO));
            assertTrue(caps.contains(Capability.ORDER_SPECIAL));
            assertTrue(caps.contains(Capability.PORTS_READ));
            assertFalse("the numbers lane has not landed", caps.contains(Capability.DIDS));

            OrderingManagerImpl mgr = ctx.getBean(OrderingManagerImpl.class);
            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(8, cmds.size()); // cancelVoiceNumber lives in the numbers lane
            Set<String> core = new HashSet<>();
            for (Class<?> c : ctx.getBean(VoiceCoreManagerImpl.class).getCommands()) {
                core.add(c.getAnnotation(APICommand.class).name());
            }
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertTrue(c.getName(), a != null);
                assertTrue("duplicate command " + a.name(), names.add(a.name()) && !core.contains(a.name()));
                if (a.name().equals("listVoicePorts")) {
                    assertEquals(new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), new HashSet<>(Arrays.asList(a.authorized())));
                } else {
                    assertEquals(a.name() + " is admin only", Arrays.asList(RoleType.Admin), Arrays.asList(a.authorized()));
                }
            }
            assertEquals(new HashSet<>(Arrays.asList("listVoiceSuburbs", "listVoiceOrderLocations", "quoteVoiceNumbers", "orderVoiceNumbers", "finishVoiceOrder", "listVoiceOrders",
                    "listVoicePorts", "linkVoicePort")), names);
            // the billable and irreversible ones are async jobs; the quote is not
            for (Class<?> c : cmds) {
                String n = c.getAnnotation(APICommand.class).name();
                boolean async = BaseAsyncCmd.class.isAssignableFrom(c);
                assertEquals(n, Arrays.asList("orderVoiceNumbers", "finishVoiceOrder", "cancelVoiceNumber").contains(n), async);
            }
            // mobile ordering is hidden: no command or parameter offers it
            for (Class<?> c : cmds) {
                for (Field f : c.getDeclaredFields()) {
                    Parameter p = f.getAnnotation(Parameter.class);
                    if (p != null && p.name().equals("kind")) {
                        assertFalse(p.description(), p.description().toLowerCase().contains("mobile"));
                    }
                }
            }
            assertTrue(Arrays.stream(mgr.getConfigKeys()).anyMatch(k -> k.key().equals("voice.sync.ports.interval")));
            assertEquals("OrderingService", mgr.getConfigComponentName());

            ResourceOwnerResolver resolver = ctx.getBean(ResourceOwnerResolver.class);
            assertTrue(resolver.handles("order") && resolver.handles("port"));
            assertFalse(resolver.handles("trunk"));
            JobRefresher refresher = ctx.getBean(JobRefresher.class);
            assertTrue(refresher.handles("order") && refresher.handles("order-finish"));
            assertFalse(refresher.handles("phone-move"));
            assertNull(mgr.domainOf("trunk", "x"));
        } finally {
            ctx.close();
        }
    }
}
