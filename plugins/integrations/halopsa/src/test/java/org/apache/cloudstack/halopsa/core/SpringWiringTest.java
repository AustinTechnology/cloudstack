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
package org.apache.cloudstack.halopsa.core;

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
import org.apache.cloudstack.halopsa.core.client.HaloRestClient;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.SyncScheduler;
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

/**
 * Loads the module's Spring context with the CloudStack services it injects replaced by mocks: proves the bean graph, the {@code @Inject}
 * points, the factory-method beans for the SPI and the command registration, without a database.
 */
public class SpringWiringTest {

    @Test
    public void contextWiresAndExposesTheSpi() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        new XmlBeanDefinitionReader(ctx).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-core-context.xml"));
        ctx.registerBean(ConfigurationDao.class, () -> mock(ConfigurationDao.class));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.refresh();
        try {
            assertTrue(ctx.getBean(HaloClient.class) instanceof HaloRestClient);
            assertNotNull(ctx.getBean(HaloWriter.class));
            assertNotNull(ctx.getBean(FeatureModes.class));
            assertNotNull(ctx.getBean(CustomerMappingService.class));
            assertNotNull(ctx.getBean(HistoryService.class));
            assertNotNull(ctx.getBean(HaloAlerts.class));
            assertNotNull(ctx.getBean(SyncScheduler.class));
            assertEquals(1, ctx.getBeansOfType(AssetLinks.class).size());
            assertTrue(ctx.getBean(AssetLinks.class).isDefault());
            HaloPsaCoreManagerImpl mgr = ctx.getBean(HaloPsaCoreManagerImpl.class);
            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(15, cmds.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
            }
            // the credential-bearing commands are marked sensitive, the secret is never in a response class
            assertTrue(names.contains("addHaloProvider") && names.contains("importHaloCustomerMappings"));
            for (java.lang.reflect.Field f : org.apache.cloudstack.halopsa.core.api.response.HaloProviderResponse.class.getDeclaredFields()) {
                assertFalse(f.getName().toLowerCase().contains("secret"));
            }
        } finally {
            ctx.close();
        }
    }
}
