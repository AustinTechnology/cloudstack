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

package org.apache.cloudstack.licensing.directory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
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

/** The directory context loads next to core's, replaces the neutral user-count default, and registers exactly its 8 admin-only commands. */
public class DirectoryWiringTest {

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader r = new XmlBeanDefinitionReader(ctx);
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/licensing/spring-licensing-core-context.xml"));
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/licensing/spring-licensing-directory-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(VMInstanceDao.class, () -> mock(VMInstanceDao.class));
        ctx.registerBean(UserDao.class, () -> mock(UserDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.registerBean(ConfigurationDao.class, () -> mock(ConfigurationDao.class));
        return ctx;
    }

    @Test
    public void theLaneReplacesTheNeutralUserCountDefault() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            assertFalse("the directory provider bean is used", ctx.getBean(LicensingProviders.class).usingDefaultUserCounts());
            assertNotNull(ctx.getBean(DirectoryManagerImpl.class));
            assertEquals(4, DirectoryConfig.all().length);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void theEightCommandsAreAdminOnlyAndNamedForTheApidocCategory() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            List<Class<?>> cmds = ctx.getBean(DirectoryManagerImpl.class).getCommands();
            assertEquals(8, cmds.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate " + a.name(), names.add(a.name()));
                assertTrue(a.name() + " must contain Spla", a.name().contains("Spla"));
                assertEquals(Arrays.asList(RoleType.Admin), Arrays.asList(a.authorized()));
            }
            assertEquals(new HashSet<>(Arrays.asList("listSplaDirectorySources", "createSplaDirectorySource", "updateSplaDirectorySource", "deleteSplaDirectorySource",
                    "testSplaDirectorySource", "refreshSplaUserCounts", "listSplaUserCounts", "updateSplaDirectoryCredentials")), names);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void theSecretIsMaskedWhereTheApiServletLooksAndEncryptedAtRest() throws ReflectiveOperationException {
        // ApiServlet blanks every request parameter whose name contains "secret"; the command must be flagged sensitive too.
        APICommand a = org.apache.cloudstack.licensing.directory.api.command.UpdateSplaDirectoryCredentialsCmd.class.getAnnotation(APICommand.class);
        assertTrue(a.requestHasSensitiveInfo());
        boolean found = false;
        for (Field f : org.apache.cloudstack.licensing.directory.api.command.UpdateSplaDirectoryCredentialsCmd.class.getDeclaredFields()) {
            Parameter p = f.getAnnotation(Parameter.class);
            if (p != null && p.name().toLowerCase().contains("secret")) {
                found = true;
                assertEquals("clientsecret", p.name());
            }
        }
        assertTrue(found);
        assertEquals("Secure", DirectoryConfig.GraphClientSecret.category());
        assertEquals("licensing.graph.client.secret", DirectoryConfig.GraphClientSecret.key());
        assertTrue("the secret's key contains 'secret', so updateConfiguration value= is masked as well", DirectoryConfig.GraphClientSecret.key().contains("secret"));
        assertEquals("off", DirectoryConfig.Mode.defaultValue());
        assertFalse(DirectoryConfig.live());
    }
}
