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
package org.apache.cloudstack.recoverylabs.sandbox;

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
import org.apache.cloudstack.api.Parameter;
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
 * Loads core's context together with the sandbox lane's, with the CloudStack services mocked: proves the bean graph, that core finds the lane's
 * implementations, and the command registration. Also holds the source scans for the rules that fail only in CI or in a live server; they are
 * copies of the scans in core's CoreWiringTest, aimed at this lane's own commands and responses.
 */
public class SandboxWiringTest {
    private static final Set<String> EXPECTED = new HashSet<>(Arrays.asList("listRecoveryLabVlans", "addRecoveryLabVlans", "removeRecoveryLabVlans",
            "listRecoveryLabScripts", "createRecoveryLabScript", "updateRecoveryLabScript", "deleteRecoveryLabScript"));
    private static final String PKG = "org.apache.cloudstack.recoverylabs.sandbox.";

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-sandbox-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void coreFindsTheLanesImplementationsAndTheSevenCommandsAreRegistered() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            RlServices services = ctx.getBean(RlServices.class);
            assertTrue(services.network() instanceof LabNetworkImpl);
            assertTrue(services.verifier() instanceof VerifierImpl);
            assertTrue(services.reaperFor(ResourceKind.VERIFIER_VM) instanceof VerifierReaper);
            for (ResourceKind k : ResourceKind.values()) {
                if (k != ResourceKind.VERIFIER_VM) {
                    assertNull("the sandbox lane reaps verifier_vm only, not " + k, services.reaperFor(k));
                }
            }
            SandboxManagerImpl mgr = ctx.getBean(SandboxManagerImpl.class);
            Set<String> names = new HashSet<>();
            for (Class<?> c : mgr.getCommands()) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate " + a.name(), names.add(a.name()));
                assertTrue(a.name() + " contains RecoveryLab (the apidoc category rule)", a.name().contains("RecoveryLab"));
                Set<RoleType> roles = new HashSet<>(Arrays.asList(a.authorized()));
                if (a.name().equals("listRecoveryLabScripts")) {
                    assertEquals(new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), roles);
                } else {
                    assertEquals(a.name() + " is admin only", new HashSet<>(Arrays.asList(RoleType.Admin)), roles);
                }
                assertFalse(a.name() + " carries no secret", a.requestHasSensitiveInfo() || a.responseHasSensitiveInfo());
            }
            assertEquals(EXPECTED, names);
            assertEquals(2, mgr.getConfigKeys().length);
            for (org.apache.cloudstack.framework.config.ConfigKey<?> k : mgr.getConfigKeys()) {
                assertTrue(k.key(), k.key().startsWith("recoverylabs.sandbox."));
            }
        } finally {
            ctx.close();
        }
    }

    private static List<Path> sources(String sub, String suffix) throws IOException {
        Path root = Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/sandbox/" + sub);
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
            if (!(src.contains("respond(") || src.contains("setResponseName(") || src.contains("(getCommandName())"))) {
                unnamed.add(p.getFileName().toString());
            }
        }
        assertEquals(7, n);
        assertTrue("responses with no name: " + unnamed, unnamed.isEmpty());
    }

    @Test
    public void aListCommandExtendsCoresListBase() throws IOException {
        for (Path p : sources("api/command", "Cmd.java")) {
            String f = p.getFileName().toString();
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            if (f.startsWith("List")) {
                assertTrue(f + " must extend RlListCmd (it names the response after the command)", src.contains("extends RlListCmd"));
            }
        }
    }

    @Test
    public void parameterNamesAreMaskedAndJsonAndListParametersHaveLength() throws Exception {
        for (Path p : sources("api/command", "Cmd.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName(PKG + "api.command." + cls);
            for (Field f : c.getDeclaredFields()) {
                Parameter a = f.getAnnotation(Parameter.class);
                if (a == null) {
                    continue;
                }
                String name = a.name().toLowerCase();
                if (name.contains("secret") || name.contains("token") || name.contains("apikey") || name.contains("credential")) {
                    fail(cls + "." + name + ": use password, privatekey, accesskey, secretkey or a name containing secret/password (masked by ApiServlet)");
                }
                if (name.equals("vlans")) {
                    assertTrue(cls + "." + name + " carries a list and needs an explicit length", a.length() >= 8192);
                }
                if (name.equals("body")) {
                    assertTrue(cls + "." + name + " carries a script of up to 64 KiB", a.length() >= 65536);
                }
            }
        }
    }

    @Test
    public void noResponseUsesJobIdOrStatusKeysOrCarriesASecret() throws Exception {
        for (Path p : sources("api/response", "Response.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName(PKG + "api.response." + cls);
            for (Field f : c.getDeclaredFields()) {
                SerializedName sn = f.getAnnotation(SerializedName.class);
                assertNotNull(cls + "." + f.getName(), sn);
                String k = sn.value();
                assertFalse(cls + " must not use the key " + k + " (the serialiser owns it)", k.equals("jobid") || k.equals("jobstatus") || k.equals("jobresult"));
                String n = f.getName().toLowerCase();
                assertFalse(cls + "." + n, n.contains("password") || n.contains("secret") || n.contains("token"));
            }
        }
    }

    /** DESIGN 2.4: a background thread runs in ManagedContextRunnable and the lane starts none of its own. The lane is called from core's run threads. */
    @Test
    public void theLaneStartsNoThreadsAndNeverClosesTheCallersTransaction() throws IOException {
        for (Path p : sources("", ".java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            String f = p.getFileName().toString();
            assertFalse(f + " starts a thread", src.contains("new Thread(") || src.contains("Executors.") || src.contains("ExecutorService") || src.contains("Timer("));
            assertFalse(f + " wraps currentTxn() in try-with-resources", src.matches("(?s).*try\\s*\\(\\s*(?:final\\s+)?TransactionLegacy\\s+\\w+\\s*=\\s*TransactionLegacy\\.currentTxn.*"));
        }
    }
}
