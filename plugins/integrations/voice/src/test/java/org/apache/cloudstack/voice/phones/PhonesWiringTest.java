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
package org.apache.cloudstack.voice.phones;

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

/** The phones context on top of core's: the bean graph, the eight commands with their roles and async shape, and the History/Jobs hooks. */
public class PhonesWiringTest {
    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader r = new XmlBeanDefinitionReader(ctx);
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-core-context.xml"));
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-phones-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void theLaneWiresRegistersItsCommandsAndTheHooks() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            PhonesManagerImpl mgr = ctx.getBean(PhonesManagerImpl.class);
            List<Class<?>> cmds = mgr.getCommands();
            Set<String> core = new HashSet<>();
            for (Class<?> c : ctx.getBean(VoiceCoreManagerImpl.class).getCommands()) {
                core.add(c.getAnnotation(APICommand.class).name());
            }
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertTrue(c.getName(), a != null);
                assertTrue("duplicate command " + a.name(), names.add(a.name()) && !core.contains(a.name()));
                Set<RoleType> roles = new HashSet<>(Arrays.asList(a.authorized()));
                switch (a.name()) {
                    case "listVoicePhones":
                        assertEquals(new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), roles);
                        break;
                    case "listVoicePhoneOptions":
                        assertEquals("read-only, for Domain Admins too (switch-gated in the manager)", new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin)), roles);
                        break;
                    case "updateVoicePhoneExtension":
                        assertEquals("Domain Admins may change an extension when the switch is on; users never", new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin)), roles);
                        break;
                    default:
                        assertEquals(a.name() + " is admin only", new HashSet<>(Arrays.asList(RoleType.Admin)), roles);
                }
                boolean async = BaseAsyncCmd.class.isAssignableFrom(c);
                assertEquals(a.name(), Arrays.asList("addVoicePhone", "updateVoicePhoneExtension", "moveVoicePhone", "reprovisionVoicePhone", "rebootVoicePhone", "removeVoicePhone").contains(a.name()), async);
                // no response or request field may carry the PIN except the dedicated reveal command
                for (Field f : c.getDeclaredFields()) {
                    assertFalse(c.getSimpleName() + "." + f.getName(), f.getName().toLowerCase().contains("pin") && !a.name().equals("getVoicePhoneRpsPin"));
                }
            }
            assertEquals(new HashSet<>(Arrays.asList("listVoicePhones", "listVoicePhoneOptions", "addVoicePhone", "updateVoicePhoneExtension", "moveVoicePhone", "reprovisionVoicePhone", "rebootVoicePhone",
                    "removeVoicePhone", "getVoicePhoneRpsPin")), names);
            for (Field f : org.apache.cloudstack.voice.phones.api.response.VoicePhoneResponse.class.getDeclaredFields()) {
                assertFalse("the list response never carries the RPS PIN: " + f.getName(), f.getName().toLowerCase().contains("pin"));
            }
            assertTrue(Arrays.stream(mgr.getConfigKeys()).anyMatch(k -> k.key().equals("voice.phones.move.wait.minutes") && "30".equals(k.defaultValue())));
            assertEquals("PhonesService", mgr.getConfigComponentName());

            ResourceOwnerResolver resolver = ctx.getBean(ResourceOwnerResolver.class);
            assertTrue(resolver.handles("phone"));
            assertFalse(resolver.handles("trunk"));
            JobRefresher refresher = ctx.getBean(JobRefresher.class);
            assertTrue(refresher.handles("phone-move"));
            assertFalse(refresher.handles("order"));
            assertNull(mgr.domainOf("trunk", "x"));
        } finally {
            ctx.close();
        }
    }
}
