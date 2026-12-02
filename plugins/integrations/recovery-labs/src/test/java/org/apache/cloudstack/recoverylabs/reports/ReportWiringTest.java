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
package org.apache.cloudstack.recoverylabs.reports;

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
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.spi.RunListener;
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
 * Loads core's context together with the reports lane's, with the CloudStack services mocked and no HaloPSA bean and no evidence lane: proves the bean
 * graph, that core finds the lane as a RunListener, and the command registration. Also holds the source scans for the rules that fail only in CI or
 * in a live server: copies of the scans in core's CoreWiringTest, aimed at this lane's own commands and responses.
 */
public class ReportWiringTest {
    private static final Set<String> EXPECTED = new HashSet<>(Arrays.asList("listRecoveryLabReports", "generateRecoveryLabReport", "downloadRecoveryLabReport",
            "sendRecoveryLabReportToHalo"));
    private static final String PKG = "org.apache.cloudstack.recoverylabs.reports.";

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(ctx);
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-core-context.xml"));
        reader.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/recovery-labs/spring-recovery-labs-reports-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    @Test
    public void coreFindsTheReportManagerAsARunListenerAndTheFourCommandsAreRegistered() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            RlServices services = ctx.getBean(RlServices.class);
            List<RunListener> listeners = services.listeners();
            assertEquals(1, listeners.size());
            assertTrue(listeners.get(0) instanceof ReportManagerImpl);
            ReportManagerImpl mgr = ctx.getBean(ReportManagerImpl.class);
            assertTrue("one bean is both the listener and the service", listeners.get(0) == mgr);
            assertNotNull(ctx.getBean(HaloGateway.class));
            Set<String> names = new HashSet<>();
            for (Class<?> c : mgr.getCommands()) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("duplicate " + a.name(), names.add(a.name()));
                assertTrue(a.name() + " contains RecoveryLab (the apidoc category rule)", a.name().contains("RecoveryLab"));
                Set<RoleType> roles = new HashSet<>(Arrays.asList(a.authorized()));
                if (a.name().equals("listRecoveryLabReports") || a.name().equals("downloadRecoveryLabReport")) {
                    assertEquals(new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), roles);
                } else {
                    assertEquals(a.name() + " is admin only", new HashSet<>(Arrays.asList(RoleType.Admin)), roles);
                }
                assertFalse(a.name() + " carries no secret", a.requestHasSensitiveInfo() || a.responseHasSensitiveInfo());
            }
            assertEquals(EXPECTED, names);
            assertEquals(2, mgr.getConfigKeys().length);
            Set<String> keys = new HashSet<>();
            for (org.apache.cloudstack.framework.config.ConfigKey<?> k : mgr.getConfigKeys()) {
                keys.add(k.key());
            }
            assertEquals(new HashSet<>(Arrays.asList("recoverylabs.halo.mode", "recoverylabs.retention.report.days")), keys);
            assertEquals("dryrun", ReportConfig.HaloMode.defaultValue());
            assertEquals("400", ReportConfig.RetentionReportDays.defaultValue());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void theLaneRunsWithoutAnyHaloPsaBeanAndSaysSoInsteadOfFailing() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            HaloGateway g = ctx.getBean(HaloGateway.class);
            assertEquals("no FeatureModes bean: Halo is off", org.apache.cloudstack.halopsa.spi.Mode.OFF, g.effectiveMode());
            assertEquals("HaloPSA is not installed", g.unavailable());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void haloPsaBeansArriveThroughTheCoreContextExports() {
        GenericApplicationContext ctx = context();
        org.apache.cloudstack.halopsa.spi.HaloSpiExports x = new org.apache.cloudstack.halopsa.spi.HaloSpiExports();
        ctx.registerBean(org.apache.cloudstack.halopsa.spi.HaloSpiExports.class, () -> x);
        ctx.refresh();
        try {
            HaloGateway g = ctx.getBean(HaloGateway.class);
            assertEquals("HaloPSA has not published yet", "HaloPSA is not installed", g.unavailable());
            org.apache.cloudstack.halopsa.spi.FeatureModes modes = org.mockito.Mockito.mock(org.apache.cloudstack.halopsa.spi.FeatureModes.class);
            org.mockito.Mockito.when(modes.modeFor(org.apache.cloudstack.halopsa.spi.Feature.TICKETS)).thenReturn(org.apache.cloudstack.halopsa.spi.Mode.LIVE);
            org.apache.cloudstack.halopsa.spi.TicketLinks links = org.mockito.Mockito.mock(org.apache.cloudstack.halopsa.spi.TicketLinks.class);
            x.publish(java.util.Collections.singletonList(links), modes);
            assertEquals("published: the lower of recoverylabs.halo.mode (dryrun) and HaloPSA's tickets mode", org.apache.cloudstack.halopsa.spi.Mode.DRYRUN,
                    g.effectiveMode());
            assertEquals(null, g.unavailable());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void everyHaloPsaBeanIsOptional() throws Exception {
        Class<?> c = Class.forName(PKG + "HaloGatewayImpl");
        int n = 0;
        for (Field f : c.getDeclaredFields()) {
            if (f.getType().getName().startsWith("org.apache.cloudstack.halopsa.")) {
                n++;
                org.springframework.beans.factory.annotation.Autowired a = f.getAnnotation(org.springframework.beans.factory.annotation.Autowired.class);
                assertNotNull(f.getName() + " must be @Autowired(required=false)", a);
                assertFalse(f.getName(), a.required());
            }
        }
        assertEquals("HaloSpiExports, TicketLinks, FeatureModes", 3, n);
        // and no other class of the lane injects a HaloPSA type
        for (Path p : sources("", ".java")) {
            if (p.getFileName().toString().equals("HaloGatewayImpl.java")) {
                continue;
            }
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            assertFalse(p.getFileName() + " reaches HaloPSA only through HaloGateway", src.contains("@Inject") && src.contains("org.apache.cloudstack.halopsa.spi.TicketLinks"));
        }
    }

    private static List<Path> sources(String sub, String suffix) throws IOException {
        Path root = Paths.get("src/main/java/org/apache/cloudstack/recoverylabs/reports/" + sub);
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
        assertEquals(4, n);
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
    public void parameterNamesAreMaskedAndParametersThatCarryJsonOrListsHaveLength() throws Exception {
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
                if (name.contains("json") || name.equals("vms") || name.equals("checks") || name.equals("evidence") || name.equals("networks") || name.equals("ids")) {
                    assertTrue(cls + "." + name + " carries JSON or a list and needs an explicit length", a.length() >= 8192);
                }
            }
        }
    }

    @Test
    public void noResponseUsesJobIdOrStatusKeysOrCarriesASecretAndEveryOneHasItsFriendlyNames() throws Exception {
        Set<String> seen = new HashSet<>();
        for (Path p : sources("api/response", "Response.java")) {
            String cls = p.getFileName().toString().replace(".java", "");
            Class<?> c = Class.forName(PKG + "api.response." + cls);
            for (Field f : c.getDeclaredFields()) {
                SerializedName sn = f.getAnnotation(SerializedName.class);
                assertNotNull(cls + "." + f.getName(), sn);
                String k = sn.value();
                seen.add(cls + ":" + k);
                assertFalse(cls + " must not use the key " + k + " (the serialiser owns it)", k.equals("jobid") || k.equals("jobstatus") || k.equals("jobresult"));
                String n = f.getName().toLowerCase();
                assertFalse(cls + "." + n, n.contains("password") || n.contains("secret") || n.contains("token"));
            }
        }
        for (String pair : new String[] {"domainid", "domain", "haloclientid", "haloclientname", "runid", "verificationjobid", "verificationjobname"}) {
            assertTrue("friendly names next to UUIDs: " + pair, seen.contains("RecoveryLabReportResponse:" + pair));
        }
    }

    /** DESIGN 2.4: the one background thread of the lane runs inside ManagedContextRunnable, and nothing wraps currentTxn() in try-with-resources. */
    @Test
    public void theOnlyThreadsAreInTheManagerInsideManagedContextAndNoTxnIsClosed() throws IOException {
        int executors = 0;
        for (Path p : sources("", ".java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            String f = p.getFileName().toString();
            boolean starts = src.contains("new Thread(") || src.contains("Executors.") || src.contains("Timer(");
            if (starts) {
                executors++;
                assertEquals("only the manager starts a thread", "ReportManagerImpl.java", f);
                assertTrue("the timer's task is a ManagedContextRunnable", src.contains("new ManagedContextRunnable()"));
                assertTrue("a single thread", src.contains("newSingleThreadScheduledExecutor"));
            }
            assertFalse(f + " wraps currentTxn() in try-with-resources", src.matches("(?s).*try\\s*\\(\\s*(?:final\\s+)?TransactionLegacy\\s+\\w+\\s*=\\s*TransactionLegacy\\.currentTxn.*"));
        }
        assertEquals(1, executors);
    }

    @Test
    public void noLogLineOrMessageNamesASecretValue() throws IOException {
        for (Path p : sources("", ".java")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            assertFalse(p.getFileName() + " logs a password", src.toLowerCase().matches("(?s).*log\\.[a-z]+\\([^;]*(password|secret|apikey)[^;]*\\);.*"));
        }
    }
}
