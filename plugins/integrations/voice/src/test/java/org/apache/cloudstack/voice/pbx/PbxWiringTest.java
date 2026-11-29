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
package org.apache.cloudstack.voice.pbx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
import org.apache.cloudstack.voice.core.VoiceCoreManagerImpl;
import org.apache.cloudstack.voice.spi.JobRefresher;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.domain.dao.DomainDetailsDao;
import com.cloud.storage.dao.VMTemplateDetailsDao;
import com.cloud.user.AccountManager;
import com.cloud.vm.UserVmService;
import com.cloud.vm.dao.NicDao;
import com.cloud.vm.dao.VMInstanceDao;

/** The PBX context on top of core's: the bean graph, the five commands and their roles, and what each one is allowed to return. */
public class PbxWiringTest {
    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader r = new XmlBeanDefinitionReader(ctx);
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-core-context.xml"));
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-pbx-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.registerBean(VMInstanceDao.class, () -> mock(VMInstanceDao.class));
        ctx.registerBean(VMTemplateDetailsDao.class, () -> mock(VMTemplateDetailsDao.class));
        ctx.registerBean(NicDao.class, () -> mock(NicDao.class));
        ctx.registerBean(UserVmService.class, () -> mock(UserVmService.class));
        return ctx;
    }

    @Test
    public void theLaneWiresRegistersItsCommandsAndKeepsSecretsOutOfResponses() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            PbxManagerImpl mgr = ctx.getBean(PbxManagerImpl.class);
            Set<String> core = new HashSet<>();
            for (Class<?> c : ctx.getBean(VoiceCoreManagerImpl.class).getCommands()) {
                core.add(c.getAnnotation(APICommand.class).name());
            }
            List<Class<?>> cmds = mgr.getCommands();
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertTrue(c.getName(), a != null);
                assertTrue("duplicate command " + a.name(), names.add(a.name()) && !core.contains(a.name()));
                boolean read = a.name().startsWith("listVoicePbx");
                assertEquals(a.name(), read ? new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)) : new HashSet<>(Arrays.asList(RoleType.Admin)),
                        new HashSet<>(Arrays.asList(a.authorized())));
            }
            assertEquals(new HashSet<>(Arrays.asList("listVoicePbxs", "listVoicePbxExtensions", "setupVoicePbx", "configureVoicePbx", "createVoiceAtaConfig")), names);
            // setupVoicePbx is synchronous on purpose (the activation code never enters CloudStack's async job table), the other two writes are async jobs
            for (Class<?> c : cmds) {
                String n = c.getAnnotation(APICommand.class).name();
                assertEquals(n, Arrays.asList("configureVoicePbx", "createVoiceAtaConfig").contains(n), BaseAsyncCmd.class.isAssignableFrom(c));
            }
            assertTrue(cmdOf(cmds, "setupVoicePbx").getAnnotation(APICommand.class).requestHasSensitiveInfo());
            assertTrue(cmdOf(cmds, "createVoiceAtaConfig").getAnnotation(APICommand.class).responseHasSensitiveInfo());
            boolean hasCode = false;
            for (Field f : cmdOf(cmds, "setupVoicePbx").getDeclaredFields()) {
                Parameter p = f.getAnnotation(Parameter.class);
                hasCode |= p != null && p.name().equals("activationcode");
            }
            assertTrue(hasCode);
            // only the ATA sheet carries a password, and it is flagged sensitive
            for (Class<?> c : new Class<?>[] {org.apache.cloudstack.voice.pbx.api.response.VoicePbxInfoResponse.class, org.apache.cloudstack.voice.pbx.api.response.VoicePbxExtensionResponse.class}) {
                for (Field f : c.getDeclaredFields()) {
                    String n = f.getName().toLowerCase();
                    assertFalse(c.getSimpleName() + "." + f.getName(), n.contains("password") && !n.startsWith("has") || n.contains("secret") || n.contains("activation"));
                }
            }
            Set<String> keys = new HashSet<>();
            for (org.apache.cloudstack.framework.config.ConfigKey<?> k : mgr.getConfigKeys()) {
                keys.add(k.key());
            }
            assertEquals(new HashSet<>(Arrays.asList("voice.pbx.watchdog.minutes", "voice.pbx.watchdog.since")), keys);
            JobRefresher refresher = ctx.getBean(PbxJobRefresher.class);
            assertTrue(refresher.handles("pbx-setup"));
            assertFalse(refresher.handles("order"));
            assertTrue(ctx.getBean(VmGateway.class) instanceof CloudStackVmGateway);
        } finally {
            ctx.close();
        }
    }

    private static Class<?> cmdOf(List<Class<?>> cmds, String name) {
        for (Class<?> c : cmds) {
            if (c.getAnnotation(APICommand.class).name().equals(name)) {
                return c;
            }
        }
        throw new IllegalStateException(name);
    }
}
