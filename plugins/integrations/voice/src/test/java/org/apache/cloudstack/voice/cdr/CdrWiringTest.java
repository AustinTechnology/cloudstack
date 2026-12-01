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
package org.apache.cloudstack.voice.cdr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistryImpl;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.voice.carrier.Capability;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.core.SchemaInstaller;
import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.spi.ResourceOwnerResolver;
import org.apache.cloudstack.voice.spi.SyncScheduler;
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

/** The CDR context loads next to core and HaloPSA's registry: the facet, the streams, the meter source, the commands and the keys. */
public class CdrWiringTest {
    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader r = new XmlBeanDefinitionReader(ctx);
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-core-context.xml"));
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-cdr-context.xml"));
        // HaloPSA's own core context declares this registry; Voice only needs the bean
        ctx.registerBean("haloBillingMeterRegistry", BillingMeterRegistryImpl.class);
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void theLaneWiresAndRegistersItsStreamsAndItsMeterSource() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            VoiceCarrierDriver otw = ctx.getBean(VoiceCarrierDriver.class);
            assertTrue(otw.capabilities().contains(Capability.CDR_EXPORT));
            assertTrue(otw.capabilities().contains(Capability.CDR_INVOICE));

            VoiceCdrManagerImpl mgr = ctx.getBean(VoiceCdrManagerImpl.class);
            assertTrue("History and Jobs visibility for the usage alert", ctx.getBeansOfType(ResourceOwnerResolver.class).containsValue(mgr));
            assertTrue(mgr.handles("usage"));
            assertTrue(mgr.start());
            SyncScheduler s = ctx.getBean(SyncScheduler.class);
            assertTrue(s.streams().containsAll(Arrays.asList("cdr", "cdr_reconcile")));
            assertTrue("the history import is registered and runs on request only", s.streams().contains(VoiceCdrManagerImpl.HISTORY_STREAM)
                    && SyncScheduler.ON_REQUEST.contains(VoiceCdrManagerImpl.HISTORY_STREAM));

            BillingMeterRegistry reg = ctx.getBean(BillingMeterRegistry.class);
            assertEquals(1, reg.sources().size());
            BillingMeterSource src = reg.sources().iterator().next();
            assertEquals("voice", src.key());
            assertFalse("dry-run only until netsip is retired", src.liveAllowed());
            Set<String> meters = new HashSet<>();
            src.meters().forEach(m -> meters.add(m.meterKey()));
            assertEquals(new HashSet<>(Arrays.asList("voice.calls", "voice.did.fnn", "voice.did.fnn_10", "voice.did.fnn_100", "voice.did.13", "voice.did.1300", "voice.did.1800",
                    "voice.did.mobile")), meters);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void commandsAreReadsForCustomersAndAdminOnlyWhereTheyShowCostOrChangeState() {
        VoiceCdrManagerImpl mgr = new VoiceCdrManagerImpl();
        List<Class<?>> cmds = mgr.getCommands();
        assertEquals(6, cmds.size());
        Set<String> names = new HashSet<>();
        Set<String> customer = new HashSet<>(Arrays.asList("listVoiceCdrs", "listVoiceUsage", "listVoiceBillingPreview"));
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
        assertTrue("the menu entry is gated on listVoiceUsage", names.contains("listVoiceUsage"));
        assertTrue(names.contains("listVoiceUnattributedCalls"));
    }

    @Test
    public void configKeysAreTheLanesOwnAndDoNotRepeatCoresOrEachOther() {
        Set<String> core = new HashSet<>();
        for (ConfigKey<?> k : VoiceConfig.all()) {
            core.add(k.key());
        }
        Set<String> mine = new HashSet<>();
        for (ConfigKey<?> k : CdrConfig.all()) {
            assertTrue("repeated or core-owned key " + k.key(), mine.add(k.key()) && !core.contains(k.key()));
        }
        assertEquals("Australia/Brisbane", CdrConfig.Timezone.defaultValue());
        assertEquals("60", CdrConfig.SettleMinutes.defaultValue());
        assertEquals("48", CdrConfig.InvoiceAlertHours.defaultValue());
        assertEquals("2026-12-01T00:00:00Z", CdrConfig.BillingStart.defaultValue());
        assertEquals("false", CdrConfig.NetsipRetired.defaultValue());
        assertTrue(core.contains("voice.international.alert.amount"));
        assertEquals("100", VoiceConfig.InternationalAlertAmount.defaultValue());
    }

    @Test
    public void theSchemaFileIsPlainIdempotentStatementsWithTheDesignIndexes() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("cdr"));
        List<String> stmts = SchemaInstaller.statements(sql);
        assertEquals(6, stmts.size());
        for (String st : stmts) {
            assertTrue(st, st.trim().startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`voice_"));
        }
        for (String needle : new String[] {"UNIQUE KEY `uk_voice_cdr_key` (`provider_id`, `call_id`, `carrier_time`)", "(`domain_id`, `start_utc`)", "(`domain_id`, `bill_snapshot_id`, `start_utc`)",
            "(`trunk_id`, `start_utc`)", "(`did_id`, `start_utc`)", "KEY `idx_voice_cdr_time` (`start_utc`)", "KEY `idx_voice_cdr_snapshot` (`bill_snapshot_id`, `start_utc`)", "KEY `idx_voice_bill_snapshot_domain` (`domain_id`, `state`)"}) {
            assertTrue(needle, sql.contains(needle));
        }
        assertFalse("retention is forever: no purge job", sql.toLowerCase().contains("partition"));
    }
}
