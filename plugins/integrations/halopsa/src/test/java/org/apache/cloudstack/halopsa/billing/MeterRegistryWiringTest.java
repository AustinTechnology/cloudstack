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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import javax.inject.Inject;

import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
import org.apache.cloudstack.halopsa.billing.engine.FakeMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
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
 * CloudStack loads {@code META-INF/cloudstack/core} as the parent context and each module as a child of it. This mirrors that: the registry context is
 * the parent, HaloPSA and a Voice-like module are siblings. The fake module loads and registers without HaloPSA present, and HaloPSA then sees its source.
 */
public class MeterRegistryWiringTest {

    /** Stands in for Voice's registration bean (an injected registry and one register call). */
    public static class FakeVoiceModule implements org.springframework.beans.factory.InitializingBean {
        @Inject
        private BillingMeterRegistry registry;
        static final FakeMeterSource SOURCE = new FakeMeterSource();

        @Override
        public void afterPropertiesSet() {
            registry.register(SOURCE);
        }
    }

    private static GenericApplicationContext registryContext() {
        GenericApplicationContext core = new GenericApplicationContext();
        new XmlBeanDefinitionReader(core).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/core/spring-halopsa-meter-registry-context.xml"));
        core.refresh();
        return core;
    }

    private static GenericApplicationContext voiceContext(GenericApplicationContext core) {
        GenericApplicationContext voice = new GenericApplicationContext(core);
        AnnotationConfigUtils.registerAnnotationConfigProcessors(voice);
        voice.registerBean(FakeVoiceModule.class);
        voice.refresh();
        return voice;
    }

    private static GenericApplicationContext haloContext(GenericApplicationContext core) {
        GenericApplicationContext halo = new GenericApplicationContext(core);
        AnnotationConfigUtils.registerAnnotationConfigProcessors(halo);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(halo);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/halopsa/spring-halopsa-billing-context.xml"));
        halo.registerBean(ConfigurationDao.class, () -> mock(ConfigurationDao.class));
        halo.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        halo.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        halo.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        halo.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        halo.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        halo.refresh();
        return halo;
    }

    @Test
    public void voiceLoadsWithoutHaloPsaAndRegisters() {
        GenericApplicationContext core = registryContext();
        GenericApplicationContext voice = voiceContext(core);
        try {
            BillingMeterRegistry registry = core.getBean(BillingMeterRegistry.class);
            assertEquals(1, registry.sources().size());
            assertEquals("voice", registry.sources().iterator().next().key());
            assertTrue(voice.getParent() == core);
        } finally {
            voice.close();
            core.close();
        }
    }

    @Test
    public void registryHaloPsaAndAFakeSourceLoadAsSiblingsAndShareTheRegistry() {
        GenericApplicationContext core = registryContext();
        GenericApplicationContext voice = voiceContext(core);
        GenericApplicationContext halo = haloContext(core);
        try {
            HaloBillingManagerImpl mgr = halo.getBean(HaloBillingManagerImpl.class);
            assertNotNull(mgr);
            BillingMeterRegistry seenByHalo = halo.getBean(BillingMeterRegistry.class);
            assertSame(core.getBean(BillingMeterRegistry.class), seenByHalo);
            assertSame(FakeVoiceModule.SOURCE, seenByHalo.sources().iterator().next());
            BillingMeterSource s = seenByHalo.sources().iterator().next();
            assertEquals(2, s.meters().size());
            // siblings: neither sees the other's beans, both see the parent's
            assertTrue(halo.getParent() == core && voice.getParent() == core);
            assertEquals(0, halo.getBeansOfType(FakeVoiceModule.class, false, false).size());
            assertEquals(0, voice.getBeansOfType(HaloBillingManagerImpl.class, false, false).size());
        } finally {
            halo.close();
            voice.close();
            core.close();
        }
    }
}
