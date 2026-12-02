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
package org.apache.cloudstack.recoverylabs.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.recoverylabs.engine.RunEngineManager;
import org.apache.cloudstack.recoverylabs.spi.RunControl;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.user.AccountManager;
import com.google.gson.annotations.SerializedName;

/**
 * Loads the module's Spring context with the CloudStack services it injects replaced by mocks: proves the bean graph, the {@code @Inject} points,
 * the stand-ins for lanes that are not installed and the command registration, without a database. Also holds the source scans for the rules that
 * fail only in CI or in a live server (response names, parameter names and lengths, apidoc, alert id).
 */
public class CoreWiringTest {
    private static final Set<String> CUSTOMER_READ = new HashSet<>(Arrays.asList("listRecoveryLabJobs", "listRecoveryLabRuns", "listRecoveryLabRunVms",
            "listRecoveryLabHistory"));
    private static final Set<String> RUN_CONTROL = new HashSet<>(Arrays.asList("startRecoveryLabRun", "cancelRecoveryLabRun"));

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        new XmlBeanDefinitionReader(ctx).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-core-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    private static List<APICommand> commands(RecoveryLabManagerImpl mgr) {
        return mgr.getCommands().stream().map(c -> {
            APICommand a = c.getAnnotation(APICommand.class);
            assertNotNull(c.getName(), a);
            return a;
        }).collect(Collectors.toList());
    }

    @Test
    public void contextWiresAndCoreRunsAloneWithStandInsForTheLanes() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            RecoveryLabManagerImpl mgr = ctx.getBean(RecoveryLabManagerImpl.class);
            assertNotNull(ctx.getBean(RunEngineManager.class));
            assertEquals("the engine manager is the RunControl the scheduler lane injects", 1, ctx.getBeansOfType(RunControl.class).size());
            RlServices services = ctx.getBean(RlServices.class);
            try {
                services.network().lease(null);
                fail("the sandbox lane is not installed");
            } catch (NotInstalledException e) {
                assertTrue(e.getMessage().contains("sandbox"));
            }
            assertTrue(services.catalog().list().isEmpty());
            assertEquals(null, services.catalog().find(1));
            assertEquals(null, services.driverFor(null, null, null));

            List<APICommand> cmds = commands(mgr);
            assertEquals(22, cmds.size());
            Set<String> names = new HashSet<>();
            for (APICommand a : cmds) {
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
                assertTrue(a.name() + " contains RecoveryLab (the apidoc category rule)", a.name().contains("RecoveryLab"));
                Set<RoleType> roles = new HashSet<>(Arrays.asList(a.authorized()));
                if (CUSTOMER_READ.contains(a.name())) {
                    assertEquals(a.name(), new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), roles);
                } else if (RUN_CONTROL.contains(a.name())) {
                    assertEquals(a.name(), new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin)), roles);
                } else {
                    assertEquals(a.name() + " is admin only", new HashSet<>(Arrays.asList(RoleType.Admin)), roles);
                }
            }
            for (String n : Arrays.asList("addRecoveryLabSource", "updateRecoveryLabSource")) {
                assertTrue(n + " carries a secret", cmds.stream().filter(a -> a.name().equals(n)).findFirst().get().requestHasSensitiveInfo());
            }
        } finally {
            ctx.close();
        }
    }

    @Test
    public void configKeysAreDarkByDefault() {
        ConfigKey<?>[] keys = RlConfig.all();
        Set<String> names = new HashSet<>();
        for (ConfigKey<?> k : keys) {
            assertTrue(k.key(), k.key().startsWith("recoverylabs."));
            assertTrue("duplicate " + k.key(), names.add(k.key()));
        }
        assertEquals("dryrun", RlConfig.Mode.defaultValue());
        assertEquals("per-domain enable, default off", "false", RlConfig.Enabled.defaultValue());
        assertTrue(RlConfig.Enabled.getScopes().contains(ConfigKey.Scope.Domain));
        assertEquals("false", RlConfig.CustomerRunEnabled.defaultValue());
        assertEquals("alert", RlConfig.SweeperMode.defaultValue());
        assertEquals("Secure", RlConfig.VspcApiSecret.category());
    }

    @Test
    public void alertTypeIs125() {
        assertEquals(125, RlAlertsImpl.ALERT_TYPE.getType());
        assertEquals("ALERT.RECOVERY.LABS", RlAlertsImpl.ALERT_TYPE.getName());
    }

    // ---------------------------------------------------------------- source scans

    private static List<Path> sources(String sub, String suffix) throws IOException {
        Path root = Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/" + sub);
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().endsWith(suffix)).collect(Collectors.toList());
        }
    }

    /** A list response without a name is serialised under the JSON key "null" and the UI shows "No Data". */
    @Test
    public void everyCommandNamesItsResponse() throws IOException {
        List<String> unnamed = new ArrayList<>();
        int n = 0;
        for (Path p : sources("core/api/command", "Cmd.java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            if (!src.contains("@APICommand")) {
                continue;
            }
            n++;
            if (!(src.contains("respond(") || src.contains("setResponseName(") || src.contains("(getCommandName())"))) {
                unnamed.add(p.getFileName().toString());
            }
        }
        assertEquals(22, n);
        assertTrue("responses with no name: " + unnamed, unnamed.isEmpty());
    }

    /** Secret parameters must carry a name ApiServlet masks; JSON parameters need an explicit length (the default is 255). */
    @Test
    public void parameterNamesAreMaskedAndJsonParametersHaveLength() throws Exception {
        for (Path p : sources("core/api/command", "Cmd.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName("org.apache.cloudstack.recoverylabs.core.api.command." + cls);
            for (Field f : c.getDeclaredFields()) {
                Parameter a = f.getAnnotation(Parameter.class);
                if (a == null) {
                    continue;
                }
                String name = a.name().toLowerCase();
                if (name.contains("secret") || name.contains("token") || name.contains("apikey") || name.contains("credential")) {
                    fail(cls + "." + name + ": use password, privatekey, accesskey, secretkey or a name containing secret/password (masked by ApiServlet)");
                }
                if (name.equals("vms") || name.equals("verifier")) {
                    assertTrue(cls + "." + name + " needs an explicit length", a.length() >= 8192);
                }
            }
        }
    }

    @Test
    public void noResponseUsesJobIdOrStatusKeysOrCarriesASecret() throws Exception {
        for (Path p : sources("core/api/response", "Response.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName("org.apache.cloudstack.recoverylabs.core.api.response." + cls);
            for (Field f : c.getDeclaredFields()) {
                SerializedName sn = f.getAnnotation(SerializedName.class);
                assertNotNull(cls + "." + f.getName(), sn);
                String k = sn.value();
                assertFalse(cls + " must not use the key " + k + " (the serialiser owns it)", k.equals("jobid") || k.equals("jobstatus") || k.equals("jobresult"));
                String n = f.getName().toLowerCase();
                assertFalse(cls + "." + n, (n.contains("password") && !n.startsWith("has")) || n.contains("secret") || n.contains("token"));
            }
        }
    }

    /** Every statement the JDBC store issues must stay on the rl_ tables of the schema files (a stand-in table name passes every unit test). */
    @Test
    public void storeSqlOnlyTouchesRlTables() throws IOException {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/core/JdbcRlStore.java")), StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("cloud\\.([a-z_]+)").matcher(src);
        Set<String> tables = new HashSet<>();
        while (m.find()) {
            tables.add(m.group(1));
        }
        String schema = SchemaInstaller.readResource(SchemaInstaller.resourceOf("10-core.sql"));
        for (String t : tables) {
            assertTrue(t + " is a core table", schema.contains("`cloud`.`" + t + "`"));
        }
        assertTrue(tables.size() >= 9);
    }
}
