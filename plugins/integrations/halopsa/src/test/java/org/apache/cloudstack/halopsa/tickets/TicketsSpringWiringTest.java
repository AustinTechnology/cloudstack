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
package org.apache.cloudstack.halopsa.tickets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
import org.apache.cloudstack.halopsa.spi.AlertSilencer;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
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

/** The tickets context loads next to core's with CloudStack services mocked: bean graph, @Inject points, the TicketLinks / AlertSilencer SPI and the command registration. */
public class TicketsSpringWiringTest {

    @Test
    public void contextWiresAndReplacesTheCoreDefaults() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-tickets-context.xml"));
        ctx.registerBean(ConfigurationDao.class, () -> mock(ConfigurationDao.class));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.refresh();
        try {
            List<TicketLinks> links = new java.util.ArrayList<>(ctx.getBeansOfType(TicketLinks.class).values());
            assertEquals(2, links.size());
            assertEquals(1, links.stream().filter(l -> !l.isDefault()).count());
            assertTrue(links.stream().filter(l -> !l.isDefault()).findFirst().get() instanceof TicketLinksImpl);
            assertEquals(2, ctx.getBeansOfType(AlertSilencer.class).size());
            HaloTicketManagerImpl mgr = ctx.getBean(HaloTicketManagerImpl.class);
            assertNotNull(ctx.getBean(TicketsWiring.class).monitor());
            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(13, cmds.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
            }
            for (String n : new String[] {"listHaloTickets", "listHaloTicketTypes", "createHaloTicket", "addHaloTicketReply"}) {
                assertTrue(n, names.contains(n));
            }
            // admin-only commands are never offered to Domain Admin or User
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                boolean portal = a.name().matches("listHaloTickets|listHaloTicketTypes|createHaloTicket|addHaloTicketReply");
                assertEquals(a.name(), portal ? 3 : 1, a.authorized().length);
            }
            // every key the lane reads is declared, and the mode key defaults to off
            assertFalse(java.util.Arrays.stream(mgr.getConfigKeys()).noneMatch(k -> k.key().equals("halopsa.tickets.mode") && "off".equals(k.defaultValue())));
            assertEquals(11, mgr.getConfigKeys().length);
        } finally {
            ctx.close();
        }
    }
}
