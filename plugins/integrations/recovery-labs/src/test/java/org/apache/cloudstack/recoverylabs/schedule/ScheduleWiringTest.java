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
package org.apache.cloudstack.recoverylabs.schedule;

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
import org.apache.cloudstack.recoverylabs.core.RlAccess;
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
 * Loads core's Spring context together with the scheduler lane's, with the CloudStack services mocked: proves the bean graph (the manager gets core's
 * RunControl, store and alerts) and the command registration. Also holds this lane's copy of the source scans of core's CoreWiringTest, aimed at its own
 * commands and responses; they never look at another lane's files.
 */
public class ScheduleWiringTest {
    private static final Set<String> EXPECTED = new HashSet<>(Arrays.asList("listRecoveryLabSchedules", "createRecoveryLabSchedule", "updateRecoveryLabSchedule",
            "deleteRecoveryLabSchedule"));
    private static final String PKG = "org.apache.cloudstack.recoverylabs.schedule.";

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-scheduler-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void theManagerIsWiredToCoreAndTheFourCommandsAreRegistered() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            ScheduleManagerImpl mgr = ctx.getBean(ScheduleManagerImpl.class);
            assertNotNull(ctx.getBean(RlAccess.class));
            assertEquals("the scheduler uses core's one RunControl, it does not add one", 1, ctx.getBeansOfType(RunControl.class).size());
            assertTrue(ctx.getBean(RunControl.class) instanceof RunEngineManager);
            assertTrue(ctx.getBean(ScheduleStore.class) instanceof JdbcScheduleStore);
            Set<String> names = new HashSet<>();
            for (Class<?> c : mgr.getCommands()) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate " + a.name(), names.add(a.name()));
                assertTrue(a.name() + " contains RecoveryLab (the apidoc category rule)", a.name().contains("RecoveryLab"));
                Set<RoleType> roles = new HashSet<>(Arrays.asList(a.authorized()));
                if (a.name().startsWith("list")) {
                    assertEquals(new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), roles);
                } else {
                    assertEquals(a.name() + " is Admin and Domain Admin (the toggle is checked in code)", new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin)), roles);
                }
                assertFalse(a.name() + " carries no secret", a.requestHasSensitiveInfo() || a.responseHasSensitiveInfo());
            }
            assertEquals(EXPECTED, names);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void configKeys() {
        ConfigKey<?>[] keys = ScheduleConfig.all();
        Set<String> names = new HashSet<>();
        for (ConfigKey<?> k : keys) {
            assertTrue(k.key(), k.key().startsWith("recoverylabs."));
            assertTrue("duplicate " + k.key(), names.add(k.key()));
        }
        assertEquals(new HashSet<>(Arrays.asList("recoverylabs.customer.schedule.enabled", "recoverylabs.schedule.min.interval.minutes", "recoverylabs.timezone")), names);
        assertEquals("false", ScheduleConfig.CustomerScheduleEnabled.defaultValue());
        assertTrue(ScheduleConfig.CustomerScheduleEnabled.getScopes().contains(ConfigKey.Scope.Domain));
        assertEquals("60", ScheduleConfig.MinIntervalMinutes.defaultValue());
        assertEquals("Australia/Perth", ScheduleConfig.Timezone.defaultValue());
        ScheduleSettings.Config c = new ScheduleSettings.Config();
        assertEquals("the defaults apply with no configuration database", "Australia/Perth", c.zone().getId());
        assertEquals(60, c.minIntervalMinutes());
    }

    // ---------------------------------------------------------------- source scans (copies of CoreWiringTest's, for this lane's files)

    private static List<Path> sources(String sub, String suffix) throws IOException {
        Path root = Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/schedule/" + sub);
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().endsWith(suffix)).collect(Collectors.toList());
        }
    }

    /** A list response without a name is serialised under the JSON key "null" and the UI shows "No Data". */
    @Test
    public void everyCommandNamesItsResponse() throws IOException {
        List<String> unnamed = new ArrayList<>();
        int n = 0;
        for (Path p : sources("api/command", "Cmd.java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            if (!src.contains("@APICommand")) {
                continue;
            }
            n++;
            if (!(src.contains("respond(") || src.contains("setResponseName(") || src.contains("new SuccessResponse(getCommandName())"))) {
                unnamed.add(p.getFileName().toString());
            }
        }
        assertEquals(4, n);
        assertTrue("responses with no name: " + unnamed, unnamed.isEmpty());
    }

    /** Secret parameters must carry a name ApiServlet masks (this lane has none); a parameter that carries a list or JSON needs an explicit length. */
    @Test
    public void parameterNamesAreMaskedAndLongParametersHaveLength() throws Exception {
        for (Path p : sources("api/command", "Cmd.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName(PKG + "api.command." + cls);
            for (Field f : c.getDeclaredFields()) {
                Parameter a = f.getAnnotation(Parameter.class);
                if (a == null) {
                    continue;
                }
                String name = a.name().toLowerCase();
                if (name.contains("secret") || name.contains("token") || name.contains("apikey") || name.contains("credential") || name.contains("password")) {
                    fail(cls + "." + name + ": a schedule has no secret");
                }
                if (name.equals("vms") || name.equals("verifier") || name.equals("checks") || name.endsWith("list") || name.endsWith("json")) {
                    assertTrue(cls + "." + name + " needs an explicit length", a.length() >= 8192);
                }
            }
        }
    }

    @Test
    public void noResponseUsesJobIdOrStatusKeysOrCarriesASecret() throws Exception {
        int fields = 0;
        for (Path p : sources("api/response", "Response.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName(PKG + "api.response." + cls);
            for (Field f : c.getDeclaredFields()) {
                SerializedName sn = f.getAnnotation(SerializedName.class);
                assertNotNull(cls + "." + f.getName(), sn);
                fields++;
                String k = sn.value();
                assertFalse(cls + " must not use the key " + k + " (the serialiser owns it)", k.equals("jobid") || k.equals("jobstatus") || k.equals("jobresult"));
                String n = f.getName().toLowerCase();
                assertFalse(cls + "." + n, n.contains("password") || n.contains("secret") || n.contains("token"));
            }
        }
        assertTrue(fields >= 15);
    }

    /** Background work runs in a ManagedContextRunnable, and nothing wraps currentTxn() in try-with-resources. */
    @Test
    public void threadsAreManagedAndTransactionsAreNotClosed() throws IOException {
        for (Path p : sources("", ".java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            assertFalse(p + " must not close currentTxn()", src.contains("try (TransactionLegacy") || src.contains("= TransactionLegacy.currentTxn()"));
            if (src.contains("Executors.")) {
                assertTrue(p + " runs its tasks in ManagedContextRunnable", src.contains("new ManagedContextRunnable()"));
            }
        }
    }

    /** Text written for a customer or to Halo says Austin Cloud; this lane writes History and an alert, and neither names the product. */
    @Test
    public void noTextNamesCloudStack() throws IOException {
        for (Path p : sources("", ".java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"[^\"\\n]*CloudStack[^\"\\n]*\"").matcher(src);
            assertFalse(p + " has a string that says CloudStack", m.find());
        }
    }
}
