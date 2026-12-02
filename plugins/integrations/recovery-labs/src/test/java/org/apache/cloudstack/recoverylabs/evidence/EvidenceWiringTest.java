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
package org.apache.cloudstack.recoverylabs.evidence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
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
import org.apache.cloudstack.recoverylabs.core.RecoveryLabManagerImpl;
import org.apache.cloudstack.recoverylabs.core.RlConfig;
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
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
 * The module's Spring context with the evidence lane added, and the source scans for the rules that fail only in CI or live. They are copies of
 * core's scans pointed at this lane's package: core's {@code CoreWiringTest} scans only core's commands. Nothing here asserts another lane's
 * files are empty.
 */
public class EvidenceWiringTest {
    private static final Set<String> EXPECTED = new HashSet<>(Arrays.asList("listRecoveryLabWorkers", "addRecoveryLabWorker", "updateRecoveryLabWorker",
            "deleteRecoveryLabWorker", "testRecoveryLabWorker", "listRecoveryLabEvidence", "downloadRecoveryLabEvidence", "updateRecoveryLabEvidenceStore",
            "testRecoveryLabEvidenceStore"));
    private static final Set<String> SCOPED = new HashSet<>(Arrays.asList("listRecoveryLabEvidence", "downloadRecoveryLabEvidence"));
    private static final String PKG = "org.apache.cloudstack.recoverylabs.evidence.api.";

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader r = new XmlBeanDefinitionReader(ctx);
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-core-context.xml"));
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-evidence-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void theLaneWiresIntoCoreThroughTheInterfacesAndOwnsExactlyNineCommands() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            RlServices services = ctx.getBean(RlServices.class);
            assertTrue(services.collector() instanceof EvidenceCollectorImpl);
            assertTrue(services.store() instanceof EvidenceStoreImpl);
            assertTrue(services.reaperFor(ResourceKind.RBD_CLONE) instanceof EvidenceReaper);
            assertTrue(services.reaperFor(ResourceKind.WORKER_MOUNT) instanceof EvidenceReaper);
            for (ResourceKind k : ResourceKind.values()) {
                if (k != ResourceKind.RBD_CLONE && k != ResourceKind.WORKER_MOUNT) {
                    assertNull(k + " is another lane's kind", services.reaperFor(k));
                }
            }
            EvidenceManagerImpl mgr = ctx.getBean(EvidenceManagerImpl.class);
            List<Class<?>> classes = mgr.getCommands();
            assertEquals(9, classes.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : classes) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate " + a.name(), names.add(a.name()));
                assertTrue(a.name() + " contains RecoveryLab (the apidoc category rule)", a.name().contains("RecoveryLab"));
                Set<RoleType> roles = new HashSet<>(Arrays.asList(a.authorized()));
                if (SCOPED.contains(a.name())) {
                    assertEquals(new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), roles);
                } else {
                    assertEquals(a.name() + " is admin only", new HashSet<>(Arrays.asList(RoleType.Admin)), roles);
                }
            }
            assertEquals(EXPECTED, names);
            assertTrue(((APICommand) classes.stream().filter(c -> c.getSimpleName().equals("UpdateRecoveryLabEvidenceStoreCmd")).findFirst().get()
                    .getAnnotation(APICommand.class)).requestHasSensitiveInfo());
            Set<String> core = new HashSet<>();
            for (Class<?> c : ctx.getBean(RecoveryLabManagerImpl.class).getCommands()) {
                core.add(c.getAnnotation(APICommand.class).name());
            }
            names.retainAll(core);
            assertTrue("every command is in exactly one lane: " + names, names.isEmpty());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void configKeysAreRegisteredWithTheDocumentedDefaults() {
        assertEquals("90", EvidenceConfig.RetentionRunDays.defaultValue());
        assertEquals("400", EvidenceConfig.RetentionFailedDays.defaultValue());
        assertEquals("recoverylabs-evidence", EvidenceConfig.Bucket.defaultValue());
        assertTrue(EvidenceConfig.RetentionRunDays.getScopes().contains(ConfigKey.Scope.Domain));
        Set<String> names = new HashSet<>();
        for (ConfigKey<?> k : RlConfig.all()) {
            names.add(k.key());
        }
        for (ConfigKey<?> k : EvidenceConfig.all()) {
            assertTrue(k.key(), k.key().startsWith("recoverylabs."));
            assertTrue("a key core already registers: " + k.key(), names.add(k.key()));
        }
        assertEquals(3, EvidenceConfig.all().length);
    }

    // ---------------------------------------------------------------- source scans

    private static List<Path> sources(String sub, String suffix) throws IOException {
        Path root = Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/evidence/" + sub);
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().endsWith(suffix)).collect(Collectors.toList());
        }
    }

    @Test
    public void everyCommandNamesItsResponse() throws IOException {
        List<String> unnamed = new ArrayList<>();
        int n = 0;
        for (Path p : sources("api/command", "Cmd.java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            n++;
            if (!(src.contains("respond(") || src.contains("setResponseName(getCommandName())") || src.contains("(getCommandName())"))) {
                unnamed.add(p.getFileName().toString());
            }
            if (src.contains("extends BaseListCmd")) {
                unnamed.add(p.getFileName() + " extends BaseListCmd directly: use RlListCmd");
            }
        }
        assertEquals(9, n);
        assertTrue("responses with no name: " + unnamed, unnamed.isEmpty());
    }

    @Test
    public void listCommandsExtendTheCoreBase() throws Exception {
        for (Path p : sources("api/command", "Cmd.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            if (cls.startsWith("List")) {
                Class<?> c = Class.forName(PKG + "command." + cls);
                assertEquals(cls, "RlListCmd", c.getSuperclass().getSimpleName());
            }
        }
    }

    /** Secret parameters carry a name ApiServlet masks (password, privatekey, accesskey, secretkey, or a name containing secret); token and apikey are NOT masked. */
    @Test
    public void parameterNamesAreMaskedAndLongParametersHaveLength() throws Exception {
        boolean sawAccess = false;
        boolean sawSecret = false;
        for (Path p : sources("api/command", "Cmd.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName(PKG + "command." + cls);
            for (Field f : c.getDeclaredFields()) {
                Parameter a = f.getAnnotation(Parameter.class);
                if (a == null) {
                    continue;
                }
                String name = a.name().toLowerCase();
                if (name.contains("token") || name.contains("apikey") || name.contains("credential")) {
                    fail(cls + "." + name + ": ApiServlet does not mask this name; use password, privatekey, accesskey or secretkey");
                }
                sawAccess |= name.equals("accesskey");
                sawSecret |= name.equals("secretkey");
                if (name.equals("hostkey")) {
                    assertTrue(cls + "." + name + " needs an explicit length: a real RSA host key is longer than 255", a.length() >= 1024);
                }
            }
        }
        assertTrue("RGW keys are accesskey and secretkey", sawAccess && sawSecret);
    }

    @Test
    public void noResponseUsesJobKeysOrCarriesASecret() throws Exception {
        for (Path p : sources("api/response", "Response.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName(PKG + "response." + cls);
            for (Field f : c.getDeclaredFields()) {
                SerializedName sn = f.getAnnotation(SerializedName.class);
                assertNotNull(cls + "." + f.getName(), sn);
                String k = sn.value();
                assertFalse(cls + " must not use the key " + k, k.equals("jobid") || k.equals("jobstatus") || k.equals("jobresult"));
                String n = f.getName().toLowerCase();
                boolean flag = n.startsWith("has");
                assertFalse(cls + "." + n, !flag && (n.contains("password") || n.contains("secret") || n.contains("token") || n.equals("privatekey")
                        || n.equals("accesskey")));
            }
        }
    }

    @Test
    public void friendlyNamesSitNextToUuids() throws Exception {
        for (String[] pair : new String[][] {{"RecoveryLabEvidenceResponse", "verificationJobName"}, {"RecoveryLabEvidenceResponse", "domain"},
            {"RecoveryLabEvidenceResponse", "vmName"}, {"RecoveryLabWorkerResponse", "name"}}) {
            Class<?> c = Class.forName(PKG + "response." + pair[0]);
            assertNotNull(pair[0] + "." + pair[1], c.getDeclaredField(pair[1]));
        }
    }

    // ---------------------------------------------------------------- schema and SQL

    private static String resource(String name) throws IOException {
        try (InputStream in = EvidenceWiringTest.class.getResourceAsStream("/org/apache/cloudstack/recoverylabs/schema/" + name)) {
            assertNotNull(name, in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void schemaIsIdempotentAndOnlyTouchesTheLanesOwnTables() throws IOException {
        String sql = resource("40-evidence.sql");
        List<String> stmts = new ArrayList<>();
        for (String s : Arrays.stream(sql.split("\n")).filter(l -> !l.trim().startsWith("--")).collect(Collectors.joining("\n")).split(";")) {
            if (!s.trim().isEmpty()) {
                stmts.add(s.trim());
            }
        }
        assertEquals(3, stmts.size());
        for (String s : stmts) {
            assertTrue(s, s.startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`rl_"));
            assertFalse("no foreign keys into another lane's tables: " + s, s.toUpperCase().contains("FOREIGN KEY") || s.toUpperCase().contains("REFERENCES"));
        }
        for (String t : new String[] {"rl_worker", "rl_evidence", "rl_evidence_store"}) {
            assertTrue(t, sql.contains("`cloud`.`" + t + "`"));
        }
        String repo = new String(Files.readAllBytes(Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/evidence/JdbcEvidenceRepo.java")), StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("cloud\\.([a-z_]+)").matcher(repo);
        Set<String> tables = new HashSet<>();
        while (m.find()) {
            tables.add(m.group(1));
        }
        assertEquals(new HashSet<>(Arrays.asList("rl_worker", "rl_evidence", "rl_evidence_store")), tables);
    }

    @Test
    public void noUserFacingStringSaysCloudStack() throws IOException {
        try (Stream<Path> s = Files.walk(Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/evidence"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                for (String line : src.split("\n")) {
                    if (line.contains("\"") && line.contains("CloudStack") && !line.trim().startsWith("*") && !line.trim().startsWith("//") && !line.contains("import ")) {
                        fail(p.getFileName() + ": " + line.trim());
                    }
                }
            }
        }
    }
}
