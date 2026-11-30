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
package org.apache.cloudstack.voice.rating;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.voice.core.VoiceServices;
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

/** The module context with the rating lane loaded next to core: the lane bean replaces core's stubs and its commands and key register. */
public class RatingWiringTest {

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-rating-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void theLaneBeanReplacesTheStubsAndRegistersItsCommandsAndKey() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            VoiceRatingManagerImpl mgr = ctx.getBean(VoiceRatingManagerImpl.class);
            VoiceServices services = ctx.getBean(VoiceServices.class);
            assertSame(mgr, services.offerings());
            assertSame(mgr, services.rating());
            assertTrue(services.hasOfferings());
            assertTrue(ctx.getBeansOfType(ResourceOwnerResolver.class).values().contains(mgr));
            assertTrue(mgr.handles("offering"));
            assertEquals(null, mgr.domainOf("offering", "any"));

            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(11, cmds.size());
            Set<String> names = new HashSet<>();
            Set<String> customer = new HashSet<>(Arrays.asList("listVoiceOfferings", "listVoiceTrunkOfferings"));
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
                if (customer.contains(a.name())) {
                    assertEquals(a.name(), new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), new HashSet<>(Arrays.asList(a.authorized())));
                } else {
                    assertEquals(a.name() + " is admin only", Arrays.asList(RoleType.Admin), Arrays.asList(a.authorized()));
                }
            }
            assertTrue(names.containsAll(Arrays.asList("createVoiceOffering", "updateVoiceOffering", "deleteVoiceOffering", "changeVoiceTrunkOffering", "testVoiceRating",
                    "createVoiceCategoryRule", "updateVoiceCategoryRule", "deleteVoiceCategoryRule", "listVoiceCategoryRules")));

            ConfigKey<?>[] keys = mgr.getConfigKeys();
            assertEquals(1, keys.length);
            assertEquals("voice.offering.default", keys[0].key());
            assertTrue(keys[0].getScopes().contains(ConfigKey.Scope.Domain));
            assertEquals("VoiceRatingManager", mgr.getConfigComponentName());
        } finally {
            ctx.close();
        }
    }
}
