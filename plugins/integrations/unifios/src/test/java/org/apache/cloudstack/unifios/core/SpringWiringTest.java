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
package org.apache.cloudstack.unifios.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.unifios.kube.KubeApiFactory;
import org.apache.cloudstack.unifios.reconcile.PfGateway;
import org.apache.cloudstack.unifios.reconcile.Reconciler;
import org.apache.cloudstack.unifios.setup.SetupJobs;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

import com.cloud.alert.AlertManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.kubernetes.cluster.dao.KubernetesClusterDao;
import com.cloud.kubernetes.cluster.dao.KubernetesClusterDetailsDao;
import com.cloud.network.rules.RulesService;
import com.cloud.network.rules.dao.PortForwardingRulesDao;
import com.cloud.server.TaggedResourceService;
import com.cloud.user.AccountManager;

/** Loads the module's Spring context with the CloudStack services it injects replaced by mocks, and checks the API contract rules of the fork. */
public class SpringWiringTest {
    private static final Set<String> EXPECTED = new HashSet<>(Arrays.asList("listUniFiOSControllers", "checkUniFiOSControllerName", "createUniFiOSController",
            "restartUniFiOSController", "deleteUniFiOSController", "listUniFiOSControllerEvents", "listUniFiOSControllerOfferings", "listUniFiOSReleases",
            "uploadUniFiOSControllerBackup", "registerUniFiOSCluster", "listUniFiOSClusters", "updateUniFiOSCluster", "deleteUniFiOSCluster",
            "createUniFiOSControllerOffering", "updateUniFiOSControllerOffering", "deleteUniFiOSControllerOffering", "restoreUniFiOSController",
            "purgeUniFiOSController"));

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        new XmlBeanDefinitionReader(ctx).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/unifios/spring-unifios-context.xml"));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(PortForwardingRulesDao.class, () -> mock(PortForwardingRulesDao.class));
        ctx.registerBean(RulesService.class, () -> mock(RulesService.class));
        ctx.registerBean(TaggedResourceService.class, () -> mock(TaggedResourceService.class));
        ctx.registerBean(KubernetesClusterDao.class, () -> mock(KubernetesClusterDao.class));
        ctx.registerBean(KubernetesClusterDetailsDao.class, () -> mock(KubernetesClusterDetailsDao.class));
        ctx.refresh();
        return ctx;
    }

    @Test
    public void contextWiresAndRegistersTheEighteenCommands() {
        GenericApplicationContext ctx = context();
        try {
            assertNotNull(ctx.getBean(UniFiOSService.class));
            assertNotNull(ctx.getBean(ControllerHistory.class));
            assertNotNull(ctx.getBean(KubeApiFactory.class));
            assertNotNull(ctx.getBean(PfGateway.class));
            assertNotNull(ctx.getBean(Reconciler.class));
            assertNotNull(ctx.getBean(SetupJobs.class));
            List<Class<?>> cmds = ctx.getBean(UniFiOSService.class).getCommands();
            assertEquals(18, cmds.size());
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = c.getAnnotation(APICommand.class);
                assertNotNull(c.getName(), a);
                assertTrue("every command name contains UniFiOS (the apidoc category): " + a.name(), a.name().contains("UniFiOS"));
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
                assertTrue(BaseCmd.class.isAssignableFrom(c));
            }
            assertEquals(EXPECTED, names);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void everyStringParameterDeclaresItsLengthAndSecretsAreNamedToBeMasked() throws Exception {
        GenericApplicationContext ctx = context();
        try {
            boolean sawPassword = false;
            boolean sawChunk = false;
            for (Class<?> c : ctx.getBean(UniFiOSService.class).getCommands()) {
                for (Field f : c.getDeclaredFields()) {
                    Parameter p = f.getAnnotation(Parameter.class);
                    if (p == null) {
                        continue;
                    }
                    String n = p.name().toLowerCase();
                    if (p.type() == BaseCmd.CommandType.STRING) {
                        // The default length is 255. Parameters that can carry more must say so, or a real request gets "431 max allowed length".
                        if (n.equals("secretchunk")) {
                            assertEquals(1_000_000, p.length());
                        } else if (n.equals("domainids")) {
                            assertEquals(4096, p.length());
                        } else {
                            assertTrue(c.getSimpleName() + "." + n, p.length() > 0 && p.length() <= 255 + 5);
                        }
                    }
                    if (n.equals("password")) {
                        sawPassword = true;
                        assertTrue(c.getName() + " must be marked as carrying a secret", c.getAnnotation(APICommand.class).requestHasSensitiveInfo());
                    }
                    if (n.equals("secretchunk")) {
                        sawChunk = true;
                        assertEquals(1_000_000, p.length());
                    }
                    assertFalse("a token or key parameter would be logged in clear: " + n, n.equals("token") || n.equals("apikey") || n.equals("key"));
                }
            }
            assertTrue(sawPassword && sawChunk);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void noResponseUsesTheSerializersJobFieldsOrCarriesASecret() throws Exception {
        GenericApplicationContext ctx = context();
        try {
            for (Class<?> c : ctx.getBean(UniFiOSService.class).getCommands()) {
                Class<?> r = c.getAnnotation(APICommand.class).responseObject();
                for (Field f : r.getDeclaredFields()) {
                    com.google.gson.annotations.SerializedName sn = f.getAnnotation(com.google.gson.annotations.SerializedName.class);
                    String n = (sn == null ? f.getName() : sn.value()).toLowerCase();
                    assertFalse(r.getSimpleName() + "." + n, n.equals("jobid") || n.equals("jobstatus"));
                    assertFalse(r.getSimpleName() + "." + n, n.contains("password") || n.contains("token") || n.contains("secret") || n.contains("pem"));
                }
            }
        } finally {
            ctx.close();
        }
    }

    @Test
    public void adminOnlyCommandsAreAdminAndTheCustomerOnesAreOpen() throws Exception {
        GenericApplicationContext ctx = context();
        try {
            for (Class<?> c : ctx.getBean(UniFiOSService.class).getCommands()) {
                APICommand a = c.getAnnotation(APICommand.class);
                String n = a.name();
                boolean open = Arrays.asList("listUniFiOSControllers", "checkUniFiOSControllerName", "createUniFiOSController", "listUniFiOSControllerEvents",
                        "listUniFiOSControllerOfferings", "listUniFiOSReleases", "uploadUniFiOSControllerBackup").contains(n);
                boolean domainAdmin = Arrays.asList("restartUniFiOSController", "deleteUniFiOSController").contains(n);
                int roles = a.authorized().length;
                assertEquals(n, open ? 3 : domainAdmin ? 2 : 1, roles);
            }
        } finally {
            ctx.close();
        }
    }
}
