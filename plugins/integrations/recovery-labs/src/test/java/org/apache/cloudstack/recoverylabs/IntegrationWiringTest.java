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
package org.apache.cloudstack.recoverylabs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.spi.ResourceReaper;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.ClusterDao;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.PluggableService;

/**
 * Integration: every lane's Spring context loaded together, as the management server loads the module directory. Each lane's own wiring test
 * loads core plus that lane only, so a clash between two lanes (same bean id, two reapers for one kind, a config key or command in two lanes)
 * shows only here. Bean definition overriding is switched off so a duplicate id fails instead of silently replacing the other lane's bean.
 */
public class IntegrationWiringTest {
    private static final String[] LANES = {"core", "restore", "sandbox", "evidence", "scheduler", "reports"};

    private static GenericApplicationContext context() throws Exception {
        GenericApplicationContext ctx = new GenericApplicationContext();
        ctx.setAllowBeanDefinitionOverriding(false);
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:META-INF/cloudstack/recovery-labs/*-context.xml");
        Set<String> names = new HashSet<>();
        for (Resource r : files) {
            names.add(r.getFilename());
            reader.loadBeanDefinitions(r);
        }
        for (String lane : LANES) {
            assertTrue("context file of lane " + lane, names.contains("spring-recovery-labs-" + lane + "-context.xml"));
        }
        assertEquals("only the six phase-1a context files: " + names, LANES.length, files.length);
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(ClusterDao.class, () -> mock(ClusterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void allLanesLoadTogetherAndFillEveryCoreSeam() throws Exception {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            RlServices s = ctx.getBean(RlServices.class);
            assertEquals("org.apache.cloudstack.recoverylabs.sandbox", s.network().getClass().getPackage().getName());
            assertEquals("org.apache.cloudstack.recoverylabs.sandbox", s.verifier().getClass().getPackage().getName());
            assertEquals("org.apache.cloudstack.recoverylabs.evidence", s.collector().getClass().getPackage().getName());
            assertEquals("org.apache.cloudstack.recoverylabs.evidence", s.store().getClass().getPackage().getName());
            assertEquals("org.apache.cloudstack.recoverylabs.restore", s.catalog().getClass().getPackage().getName());
            assertTrue("restore drivers", s.drivers().size() >= 3);
            assertTrue("the reports listener", s.listeners().stream().anyMatch(l -> l.getClass().getPackage().getName().endsWith(".reports")));
            assertTrue("the restore orphan scanner", s.scanners().stream().anyMatch(o -> o.getClass().getPackage().getName().endsWith(".restore")));

            Map<String, ResourceReaper> reapers = ctx.getBeansOfType(ResourceReaper.class);
            List<String> problems = new ArrayList<>();
            for (ResourceKind k : ResourceKind.values()) {
                List<String> owners = new ArrayList<>();
                for (Map.Entry<String, ResourceReaper> e : reapers.entrySet()) {
                    if (e.getValue().handles(k)) {
                        owners.add(e.getKey());
                    }
                }
                if (owners.size() > 1) {
                    problems.add(k + " has " + owners);
                }
                // VLAN_LEASE is released by core's ResourceReaping through LabNetwork; CS_INSTANCE belongs to the KVM drivers (phase 1c).
                if (owners.isEmpty() && k != ResourceKind.CS_INSTANCE && k != ResourceKind.VLAN_LEASE) {
                    problems.add(k + " has no reaper");
                }
            }
            assertTrue(problems.toString(), problems.isEmpty());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void commandsAndConfigKeysAreUniqueAcrossLanes() throws Exception {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            Map<String, String> commands = new HashMap<>();
            List<String> problems = new ArrayList<>();
            for (Map.Entry<String, PluggableService> e : ctx.getBeansOfType(PluggableService.class).entrySet()) {
                for (Class<?> c : e.getValue().getCommands()) {
                    String name = c.getAnnotation(APICommand.class).name();
                    if (!name.contains("RecoveryLab")) {
                        problems.add(name + " lacks RecoveryLab (apidoc category)");
                    }
                    String prev = commands.put(name, e.getKey());
                    if (prev != null) {
                        problems.add(name + " in " + prev + " and " + e.getKey());
                    }
                }
            }
            assertEquals("phase-1a commands (22 core + 6 restore + 7 sandbox + 9 evidence + 4 scheduler + 4 reports)", 52, commands.size());

            Map<String, String> keys = new HashMap<>();
            for (Map.Entry<String, Configurable> e : ctx.getBeansOfType(Configurable.class).entrySet()) {
                ConfigKey<?>[] own = e.getValue().getConfigKeys();
                if (own == null) {
                    continue;
                }
                for (ConfigKey<?> k : own) {
                    String prev = keys.put(k.key(), e.getKey());
                    if (prev != null && !prev.equals(e.getKey())) {
                        problems.add("config key " + k.key() + " in " + prev + " and " + e.getKey());
                    }
                }
            }
            assertTrue("dark defaults: recoverylabs.mode", "dryrun".equals(defaultOf(ctx, "recoverylabs.mode")));
            assertEquals("false", defaultOf(ctx, "recoverylabs.enabled"));
            assertEquals("alert", defaultOf(ctx, "recoverylabs.sweeper.mode"));
            assertEquals("dryrun", defaultOf(ctx, "recoverylabs.halo.mode"));
            assertEquals("false", defaultOf(ctx, "recoverylabs.restore.labclone.enabled"));
            assertTrue(problems.toString(), problems.isEmpty());
        } finally {
            ctx.close();
        }
    }

    private static String defaultOf(GenericApplicationContext ctx, String key) {
        for (Configurable c : ctx.getBeansOfType(Configurable.class).values()) {
            if (c.getConfigKeys() == null) {
                continue;
            }
            for (ConfigKey<?> k : c.getConfigKeys()) {
                if (k.key().equals(key)) {
                    return k.defaultValue();
                }
            }
        }
        throw new AssertionError("no config key " + key);
    }
}
