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
package org.apache.cloudstack.voice.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.voice.carrier.Capability;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.carrier.otw.OtwDriver;
import org.apache.cloudstack.voice.carrier.otw.OtwFacetFactories;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.PbxDirectory;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.VoiceTrunkService;
import org.apache.cloudstack.voice.spi.WriteGuard;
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
 * points, the SPI resolver and its stubs, and the command registration, without a database.
 */
public class SpringWiringTest {

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        new XmlBeanDefinitionReader(ctx).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-core-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void contextWiresAndExposesTheSpi() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            assertNotNull(ctx.getBean(HistoryService.class));
            assertNotNull(ctx.getBean(JobService.class));
            assertNotNull(ctx.getBean(AssignmentService.class));
            assertNotNull(ctx.getBean(LimitService.class));
            assertNotNull(ctx.getBean(WriteGuard.class));
            assertNotNull(ctx.getBean(org.apache.cloudstack.voice.spi.VoiceAccess.class));
            assertNotNull(ctx.getBean(VoiceAlerts.class));
            assertNotNull(ctx.getBean(SyncScheduler.class));
            assertNotNull(ctx.getBean(PbxDirectory.class));
            assertEquals(1, ctx.getBeansOfType(VoiceCarrierDriver.class).size());
            VoiceCarrierDriver otw = ctx.getBean(VoiceCarrierDriver.class);
            assertTrue(otw instanceof OtwDriver);
            assertEquals("otw", otw.type());
            assertTrue("no lane has landed: no facet is advertised", otw.capabilities().isEmpty());
            try {
                otw.numbers(null);
                fail();
            } catch (UnsupportedOperationException e) {
                assertTrue(e.getMessage().contains("Not supported by this carrier"));
            }

            VoiceCoreManagerImpl mgr = ctx.getBean(VoiceCoreManagerImpl.class);
            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(20, cmds.size());
            Set<String> names = new HashSet<>();
            Set<String> customer = new HashSet<>(Arrays.asList("listVoiceAssignments", "listVoiceLimits", "listVoiceEvents", "listVoiceJobs"));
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
            assertTrue(names.containsAll(Arrays.asList("addVoiceProvider", "revealVoicePbxAdminPassword", "importVoiceAssignments", "registerVoicePbx", "testVoiceProvider")));
            // credentials are write-only: no response class carries a secret field, except the one that exists to reveal it
            for (String r : new String[] {"VoiceProviderResponse", "VoicePbxResponse", "VoiceAssignmentResponse", "VoiceJobResponse", "VoiceEventResponse"}) {
                Class<?> cls = classOf("org.apache.cloudstack.voice.core.api.response." + r);
                for (Field f : cls.getDeclaredFields()) {
                    String n = f.getName().toLowerCase();
                    assertFalse(r + "." + n, (n.contains("password") && !n.startsWith("has")) || n.contains("secret") || n.contains("token"));
                }
            }
            for (String name : Arrays.asList("addVoiceProvider", "updateVoiceProvider", "registerVoicePbx", "updateVoicePbx", "testVoiceProvider")) {
                APICommand a = cmds.stream().map(c -> c.getAnnotation(APICommand.class)).filter(x -> x.name().equals(name)).findFirst().get();
                if (!name.equals("testVoiceProvider")) {
                    assertTrue(name + " is marked as carrying sensitive input", a.requestHasSensitiveInfo());
                }
            }

            ConfigKey<?>[] keys = mgr.getConfigKeys();
            Set<String> kn = new HashSet<>();
            for (ConfigKey<?> k : keys) {
                assertTrue("duplicate key " + k.key(), kn.add(k.key()));
            }
            assertTrue(kn.containsAll(Arrays.asList("voice.enabled", "voice.selfservice.destinations", "voice.selfservice.pstn.countries", "voice.selfservice.trunk.edit",
                    "voice.selfservice.trunk.credentials", "voice.selfservice.phone.extension", "voice.selfservice.ipnd.edit", "voice.limit.trunks", "voice.limit.dids",
                    "voice.limit.channels", "voice.limit.pbxs", "voice.limit.phones", "voice.international.alert.amount", "voice.numbers.mode", "voice.ordering.mode", "voice.pbx.mode", "voice.phones.mode",
                    "voice.write.allowlist", "voice.otw.budget.per.minute", "voice.otw.login.max.per.hour", "voice.job.timeout.seconds", "voice.yeastar.poll.interval")));
            assertEquals("-1", VoiceConfig.LimitTrunks.defaultValue());
            assertEquals("false", VoiceConfig.SelfServiceTrunkEdit.defaultValue());
            assertEquals("AU", VoiceConfig.SelfServicePstnCountries.defaultValue());
            assertEquals("dryrun", VoiceConfig.NumbersMode.defaultValue());
            assertTrue("domain scope", VoiceConfig.Enabled.getScopes().contains(ConfigKey.Scope.Domain));
            assertFalse("modes are global", VoiceConfig.NumbersMode.getScopes().contains(ConfigKey.Scope.Domain));

            // the owning lane has not landed: the cross-lane interfaces answer with stubs that throw
            VoiceServices services = ctx.getBean(VoiceServices.class);
            try {
                services.trunks().find("76778");
                fail();
            } catch (UnsupportedOperationException e) {
                assertTrue(e.getMessage().contains("numbers lane"));
            }
            try {
                services.offerings().didPrice(1, "fnn");
                fail();
            } catch (UnsupportedOperationException e) {
                assertTrue(e.getMessage().contains("rating lane"));
            }
            assertFalse(services.hasTrunks());
        } finally {
            ctx.close();
        }
    }

    private static Class<?> classOf(String n) {
        try {
            return Class.forName(n);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(n, e);
        }
    }

    @Test
    public void aLaneBeanOfTheSameInterfaceReplacesTheStubAndAdvertisesItsFacet() {
        GenericApplicationContext ctx = context();
        VoiceTrunkService lane = mock(VoiceTrunkService.class);
        OtwFacetFactories.Numbers numbers = session -> mock(CarrierNumbers.class);
        ctx.registerBean("laneTrunkService", VoiceTrunkService.class, () -> lane);
        ctx.registerBean("laneOtwNumbers", OtwFacetFactories.Numbers.class, () -> numbers);
        ctx.refresh();
        try {
            assertSame(lane, ctx.getBean(VoiceServices.class).trunks());
            assertTrue(ctx.getBean(VoiceServices.class).hasTrunks());
            assertTrue(ctx.getBean(VoiceCarrierDriver.class).capabilities().contains(Capability.TRUNKS));
            assertTrue(ctx.getBean(VoiceCarrierDriver.class).capabilities().contains(Capability.DIALPLANS));
            assertFalse(ctx.getBean(VoiceCarrierDriver.class).capabilities().contains(Capability.CDR_EXPORT));
            // the stub is still what unrelated lanes get
            try {
                ctx.getBean(VoiceServices.class).numbers().ratingTrunk("61", java.time.Instant.now());
                fail();
            } catch (UnsupportedOperationException expected) {
                assertNotNull(new TrunkSpec());
            }
        } finally {
            ctx.close();
        }
    }
}
