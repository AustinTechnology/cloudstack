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
package org.apache.cloudstack.recoverylabs.restore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
import org.apache.cloudstack.api.BaseCmd.CommandType;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.recoverylabs.core.RlConfig;
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.core.SchemaInstaller;
import org.apache.cloudstack.recoverylabs.spi.RestoreDriver;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.ClusterDao;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.user.AccountManager;
import com.google.gson.annotations.SerializedName;

/**
 * The restore lane's copy of the scans core's CoreWiringTest runs over core's commands, because these rules fail only in CI or live: command and response
 * names, secret parameter names (ApiServlet masks only password, secretkey, accesskey, privatekey or a name containing secret), explicit lengths for JSON
 * and list parameters, the response keys the serialiser owns, and the apidoc category. It also loads the module's Spring context with the restore lane's
 * context added, to prove the beans core's {@code RlServices} looks for are found. It never asserts that another lane's file is empty.
 */
public class RestoreWiringTest {
    private static final Set<String> EXPECTED = new HashSet<>(Arrays.asList("listRecoveryLabTargets", "addRecoveryLabTarget", "updateRecoveryLabTarget",
            "deleteRecoveryLabTarget", "testRecoveryLabTarget", "listRecoveryLabRestorePoints"));

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-restore-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.registerBean(ClusterDao.class, () -> mock(ClusterDao.class));
        return ctx;
    }

    private static List<APICommand> commands(RestoreManagerImpl mgr) {
        return mgr.getCommands().stream().map(c -> {
            APICommand a = c.getAnnotation(APICommand.class);
            assertNotNull(c.getName(), a);
            return a;
        }).collect(Collectors.toList());
    }

    @Test
    public void contextWiresAndCoreFindsTheRestoreLane() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            RlServices services = ctx.getBean(RlServices.class);
            List<String> keys = new ArrayList<>();
            for (RestoreDriver d : services.drivers()) {
                keys.add(d.key());
            }
            assertEquals("ordered: the test driver first, the default next, the fallback, then the 1c drivers", Arrays.asList("lab-clone", "pve-ir", "pve-newvm", "kvm-publish", "kvm-ovirt"),
                    keys);
            RestoreDriver chosen = services.driverFor(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.PROXMOX);
            assertNotNull("with the shipped defaults a Proxmox backup restores to Proxmox", chosen);
            assertEquals("pve-ir is the phase 1a default and lab-clone is off", "pve-ir", chosen.key());
            assertNull("native KVM is phase 1c", services.driverFor(SourceKind.VBR, TargetKind.KVM, BackupPlatform.PROXMOX));
            assertNull("Cloud Connect recovery is phase 1b and off", services.driverFor(SourceKind.CC_RECOVERY, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
            assertTrue(services.catalog() instanceof TargetCatalogImpl);
            assertEquals(1, services.scanners().size());
            for (ResourceKind k : Arrays.asList(ResourceKind.VEEAM_IR_SESSION, ResourceKind.VEEAM_RESTORE_SESSION, ResourceKind.VEEAM_PUBLISH, ResourceKind.PVE_VM,
                    ResourceKind.RBD_IMAGE)) {
                assertTrue(k.db(), services.reaperFor(k) instanceof RestoreReaper);
            }
            for (ResourceKind k : Arrays.asList(ResourceKind.VERIFIER_VM, ResourceKind.RBD_CLONE, ResourceKind.WORKER_MOUNT, ResourceKind.VLAN_LEASE)) {
                assertNull(k.db() + " belongs to another lane", services.reaperFor(k));
            }
            RestoreManagerImpl mgr = ctx.getBean(RestoreManagerImpl.class);
            List<APICommand> cmds = commands(mgr);
            assertEquals(6, cmds.size());
            Set<String> names = new HashSet<>();
            for (APICommand a : cmds) {
                assertTrue("duplicate " + a.name(), names.add(a.name()));
                assertTrue(a.name() + " contains RecoveryLab (the apidoc category rule)", a.name().contains("RecoveryLab"));
                assertEquals(a.name() + " is admin only", new HashSet<>(Arrays.asList(RoleType.Admin)), new HashSet<>(Arrays.asList(a.authorized())));
            }
            assertEquals(EXPECTED, names);
            for (String n : Arrays.asList("addRecoveryLabTarget", "updateRecoveryLabTarget")) {
                assertTrue(n + " carries a secret", cmds.stream().filter(a -> a.name().equals(n)).findFirst().get().requestHasSensitiveInfo());
            }
            assertFalse("no response carries a secret", cmds.stream().anyMatch(APICommand::responseHasSensitiveInfo));
        } finally {
            ctx.close();
        }
    }

    // ---------------------------------------------------------------- scans over this lane's sources

    private static List<Path> sources(String sub, String suffix) throws IOException {
        Path root = Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/restore/" + sub);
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
            if (!(src.contains("respond(") || src.contains("setResponseName(") || src.contains("(getCommandName())"))) {
                unnamed.add(p.getFileName().toString());
            }
        }
        assertEquals(6, n);
        assertTrue("responses with no name: " + unnamed, unnamed.isEmpty());
    }

    /** Secret parameters must carry a name ApiServlet masks; JSON and list parameters need an explicit length (the default 255 gives HTTP 431 for a real plan). */
    @Test
    public void parameterNamesAreMaskedAndJsonAndListParametersHaveLength() throws Exception {
        for (Path p : sources("api/command", "Cmd.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName("org.apache.cloudstack.recoverylabs.restore.api.command." + cls);
            for (Field f : c.getDeclaredFields()) {
                Parameter a = f.getAnnotation(Parameter.class);
                if (a == null) {
                    continue;
                }
                String name = a.name().toLowerCase();
                boolean masked = name.contains("secret") || name.contains("password") || name.contains("privatekey") || name.contains("accesskey");
                boolean publicId = name.equals("tokenid");
                if (!masked && ((name.contains("token") && !publicId) || name.contains("apikey") || name.contains("credential"))) {
                    fail(cls + "." + name + ": use password, privatekey, accesskey, secretkey or a name containing secret (masked by ApiServlet)");
                }
                if (name.contains("secret") || name.contains("password")) {
                    assertTrue(cls + "." + name + " is a secret, so its command is marked sensitive", c.getAnnotation(APICommand.class).requestHasSensitiveInfo());
                }
                if (a.type() == CommandType.LIST || a.type() == CommandType.MAP || name.equals("vms") || name.equals("checks") || name.equals("evidence")
                        || name.equals("networks") || name.equals("cron")) {
                    assertTrue(cls + "." + name + " needs an explicit length", a.length() >= 8192);
                }
            }
        }
    }

    @Test
    public void noResponseUsesJobIdOrStatusKeysOrCarriesASecretAndEachHasFriendlyNames() throws Exception {
        int seen = 0;
        for (Path p : sources("api/response", "Response.java")) {
            seen++;
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName("org.apache.cloudstack.recoverylabs.restore.api.response." + cls);
            Set<String> keys = new HashSet<>();
            for (Field f : c.getDeclaredFields()) {
                SerializedName sn = f.getAnnotation(SerializedName.class);
                assertNotNull(cls + "." + f.getName(), sn);
                String k = sn.value();
                keys.add(k);
                assertFalse(cls + " must not use the key " + k + " (the serialiser owns it)", k.equals("jobid") || k.equals("jobstatus") || k.equals("jobresult"));
                String n = f.getName().toLowerCase();
                boolean flag = n.startsWith("has");
                assertFalse(cls + "." + n + " would return a secret", (n.contains("password") || n.contains("secret") || n.contains("token") && !n.equals("tokenid")) && !flag);
            }
            if (cls.equals("RecoveryLabTargetResponse")) {
                assertTrue(keys.containsAll(Arrays.asList("id", "name", "clusterid", "clustername", "targetid")));
            }
            if (cls.equals("RecoveryLabRestorePointResponse")) {
                assertTrue(keys.containsAll(Arrays.asList("sourceid", "sourcename", "backupobjectid", "backupobjectname")));
            }
        }
        assertEquals(2, seen);
    }

    @Test
    public void configKeysAreDarkByDefaultAndDoNotClashWithCore() {
        Set<String> names = new HashSet<>();
        for (ConfigKey<?> k : RlConfig.all()) {
            names.add(k.key());
        }
        for (ConfigKey<?> k : RestoreConfig.all()) {
            assertTrue(k.key(), k.key().startsWith("recoverylabs.restore."));
            assertTrue("duplicate " + k.key(), names.add(k.key()));
        }
        assertEquals("pve-ir", RestoreConfig.Driver.defaultValue());
        assertEquals("the test driver is off", "false", RestoreConfig.LabCloneEnabled.defaultValue());
        assertEquals("phase 1b is off", "false", RestoreConfig.CcRecoveryEnabled.defaultValue());
        assertEquals("pve-ir", new RestoreSettings.FromConfig().driverKey());
        assertFalse(new RestoreSettings.FromConfig().labCloneEnabled());
        assertFalse(new RestoreSettings.FromConfig().ccRecoveryEnabled());
        assertEquals(30, new RestoreSettings.FromConfig().restoreTimeoutMinutes());
    }

    // ---------------------------------------------------------------- schema and SQL

    @Test
    public void theTargetSchemaIsIdempotentAndHoldsTheEncryptedSecret() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("20-restore.sql"));
        assertNotNull(sql);
        List<String> stmts = SchemaInstaller.statements(sql);
        assertEquals(1, stmts.size());
        String s = stmts.get(0).trim().replaceAll("\\s+", " ");
        assertTrue(s, s.startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`rl_target`"));
        assertTrue("the secret column is encrypted at rest and named for it", s.contains("`tokensecret_enc`"));
        assertFalse("no foreign keys into another lane's tables", s.toUpperCase().contains("FOREIGN KEY"));
        for (String col : Arrays.asList("kind", "cluster_id", "pve_api", "token_id", "pool", "vmid_min", "vmid_max", "tag", "staging_storage", "restore_storage", "verifier_template",
                "worker_id", "max_concurrent_runs", "readiness", "readiness_detail")) {
            assertTrue(col, s.contains("`" + col + "`"));
        }
        assertEquals("balanced parentheses", s.chars().filter(c -> c == '(').count(), s.chars().filter(c -> c == ')').count());
    }

    /** Every statement the JDBC store issues must stay on rl_target (and read core's rl_lab to see whether a lab uses a target, and the evidence lane's rl_worker
     * to turn a worker UUID into its id and back). */
    @Test
    public void storeSqlOnlyTouchesTheTargetTable() throws IOException {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/restore/JdbcTargetStore.java")), StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("cloud\\.([a-z_]+)").matcher(src);
        Set<String> tables = new HashSet<>();
        while (m.find()) {
            tables.add(m.group(1));
        }
        assertEquals(new HashSet<>(Arrays.asList("rl_target", "rl_lab", "rl_worker")), tables);
        assertFalse("rl_worker is only read", src.matches("(?s).*(UPDATE|INSERT INTO|DELETE FROM) cloud\\.rl_worker.*"));
        String targetSchema = SchemaInstaller.readResource(SchemaInstaller.resourceOf("20-restore.sql"));
        assertTrue(targetSchema.contains("`cloud`.`rl_target`"));
        assertTrue("the secret is cleared when a target is deleted", src.contains("tokensecret_enc = NULL"));
    }

    @Test
    public void noLogLineOrMessageCanCarryTheTokenSecret() throws IOException {
        // the secret only ever travels in TargetRef.config and the PveRest header; nothing in this lane formats it into text
        try (Stream<Path> s = Files.walk(Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/restore"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                for (String line : src.split("\n")) {
                    boolean logs = line.contains("LOG.") || line.contains("note(") || line.contains("history.record") || line.contains("new CloudRuntimeException")
                            || line.contains("setReadinessDetail") || line.contains("r.warn(") || line.contains("r.fail(");
                    if (logs && (line.contains("PVE_TOKEN_SECRET") || line.contains("tokenSecret") || line.contains("getTokenSecret") || line.contains("password"))) {
                        fail(p.getFileName() + " formats a secret into text: " + line.trim());
                    }
                }
            }
        }
    }
}
