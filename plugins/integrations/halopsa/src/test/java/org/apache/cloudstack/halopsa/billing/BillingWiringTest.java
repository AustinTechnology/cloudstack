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
package org.apache.cloudstack.halopsa.billing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.MappingUsageChecker;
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

/** The core and billing contexts together, with the CloudStack services mocked: bean graph, the SPI replacements and the command list. */
public class BillingWiringTest {

    @Test
    public void billingContextWiresAndReplacesTheSpiDefaults() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-billing-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/core/spring-halopsa-meter-registry-context.xml"));
        ctx.registerBean(ConfigurationDao.class, () -> mock(ConfigurationDao.class));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.refresh();
        try {
            Set<BillingQuantities> real = new HashSet<>();
            for (BillingQuantities b : ctx.getBeansOfType(BillingQuantities.class).values()) {
                if (!b.isDefault()) {
                    real.add(b);
                }
            }
            assertEquals(1, real.size());
            assertEquals(2, ctx.getBeansOfType(MappingUsageChecker.class).size());
            HaloBillingManagerImpl mgr = ctx.getBean(HaloBillingManagerImpl.class);
            assertNotNull(mgr);
            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(15, cmds.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
                // billable actions are root-admin only
                assertEquals(1, a.authorized().length);
            }
            assertTrue(names.contains("approveHaloBillingRun") && names.contains("applyHaloBillingRun"));
            assertEquals("halopsa.billing.mode", mgr.getConfigKeys()[0].key());
            assertEquals("off", mgr.getConfigKeys()[0].defaultValue());
        } finally {
            ctx.close();
        }
    }
}
