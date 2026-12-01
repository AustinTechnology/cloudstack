package org.apache.cloudstack.voice.numbers;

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

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.voice.carrier.Capability;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.core.SyncSchedulerImpl;
import org.apache.cloudstack.voice.core.VoiceCoreManagerImpl;
import org.apache.cloudstack.voice.core.VoiceServices;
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
import com.cloud.serializer.Param;

/**
 * The module context with the numbers lane loaded next to core's, CloudStack services mocked: the bean graph and the {@code @Inject} points, that
 * the lane's beans replace core's stubs, the capabilities the carrier now advertises, the 22 commands with their roles, the secret-carrying
 * responses, the ConfigKeys (no clash with core's) and the eight streams.
 */
public class NumbersWiringTest {
    private static final Set<String> READS = new HashSet<>(Arrays.asList("listVoiceTrunks", "listVoiceNumbers", "listVoiceDialplans", "listVoiceEmergencyLocations", "listVoiceCallFlows"));
    private static final Set<String> EDITS = new HashSet<>(Arrays.asList("updateVoiceTrunk", "rotateVoiceTrunkPassword", "revealVoiceTrunkPassword", "updateVoiceNumberRouting",
            "updateVoiceNumber", "setVoiceNumberEmergencyLocation", "createVoiceDialplan", "updateVoiceDialplan", "deleteVoiceDialplan", "assignVoiceDialplanNumbers",
            "searchVoiceEmergencyAddress", "createVoiceEmergencyLocation", "replaceVoiceEmergencyLocation", "assignVoiceEmergencyLocationNumbers"));
    private static final Set<String> ADMIN = new HashSet<>(Arrays.asList("addVoiceTrunk", "deleteVoiceTrunk", "addVoiceTeamsDirectRouting", "updateVoiceTeamsChannels",
            "cancelVoiceTeamsDirectRouting", "addVoiceTeamsOperatorConnect", "cancelVoiceNumber", "deleteVoiceEmergencyLocation", "setVoiceEmergencyLocationLocId",
            "matchVoiceEmergencyLocations"));

    private static GenericApplicationContext context() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        AnnotationConfigUtils.registerAnnotationConfigProcessors(ctx);
        XmlBeanDefinitionReader r = new XmlBeanDefinitionReader(ctx);
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-core-context.xml"));
        r.loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/voice/spring-voice-numbers-context.xml"));
        ctx.registerBean(DomainDao.class, () -> mock(DomainDao.class));
        ctx.registerBean(DomainDetailsDao.class, () -> mock(DomainDetailsDao.class));
        ctx.registerBean(AlertManager.class, () -> mock(AlertManager.class));
        ctx.registerBean(DataCenterDao.class, () -> mock(DataCenterDao.class));
        ctx.registerBean(AccountManager.class, () -> mock(AccountManager.class));
        return ctx;
    }

    private static APICommand api(Class<?> c) {
        APICommand a = c.getAnnotation(APICommand.class);
        assertNotNull(c.getName(), a);
        return a;
    }

    @Test
    public void theLaneWiresReplacesTheStubsAndAdvertisesItsFacets() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            VoiceServices services = ctx.getBean(VoiceServices.class);
            assertTrue(services.hasTrunks());
            assertTrue(services.trunks() instanceof VoiceTrunkServiceImpl);
            assertTrue("the number service is the lane's, not core's stub", services.numbers() instanceof VoiceNumberServiceImpl);
            Set<Capability> caps = ctx.getBean(VoiceCarrierDriver.class).capabilities();
            assertTrue(caps.containsAll(Arrays.asList(Capability.TRUNKS, Capability.DIDS, Capability.DIALPLANS, Capability.IPND, Capability.CALLFLOWS_READ, Capability.TEAMS_DR, Capability.TEAMS_OC)));
            assertFalse("no CDR facet yet in this tree", caps.contains(Capability.CDR_EXPORT));
            for (ResourceOwnerResolver rr : ctx.getBeansOfType(ResourceOwnerResolver.class).values()) {
                assertTrue(rr.handles("trunk") && rr.handles("number") && rr.handles("dialplan") && !rr.handles("pbx"));
            }
            assertEquals(1, ctx.getBeansOfType(ResourceOwnerResolver.class).size());
        } finally {
            ctx.close();
        }
    }

    @Test
    public void twentyTwoCommandsWithTheRolesOfDesign51() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            VoiceNumbersManagerImpl mgr = ctx.getBean(VoiceNumbersManagerImpl.class);
            List<Class<?>> cmds = mgr.getCommands();
            assertEquals(29, cmds.size());
            Set<String> core = new HashSet<>();
            for (Class<?> c : ctx.getBean(VoiceCoreManagerImpl.class).getCommands()) {
                core.add(api(c).name());
            }
            Set<String> names = new HashSet<>();
            for (Class<?> c : cmds) {
                APICommand a = api(c);
                assertTrue("duplicate command " + a.name(), names.add(a.name()));
                assertFalse("clashes with a core command: " + a.name(), core.contains(a.name()));
                Set<RoleType> roles = new HashSet<>(Arrays.asList(a.authorized()));
                if (READS.contains(a.name())) {
                    assertEquals(a.name(), new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin, RoleType.User)), roles);
                } else if (EDITS.contains(a.name())) {
                    assertEquals(a.name() + ": Users are read-only (D15)", new HashSet<>(Arrays.asList(RoleType.Admin, RoleType.DomainAdmin)), roles);
                } else {
                    assertTrue(a.name() + " must be listed as admin-only", ADMIN.contains(a.name()));
                    assertEquals(a.name(), new HashSet<>(Arrays.asList(RoleType.Admin)), roles);
                }
            }
            assertEquals(new HashSet<>(Arrays.asList(
                    "listVoiceTrunks", "addVoiceTrunk", "updateVoiceTrunk", "rotateVoiceTrunkPassword", "revealVoiceTrunkPassword", "deleteVoiceTrunk", "addVoiceTeamsDirectRouting",
                    "updateVoiceTeamsChannels", "cancelVoiceTeamsDirectRouting", "addVoiceTeamsOperatorConnect", "listVoiceNumbers", "updateVoiceNumberRouting", "updateVoiceNumber",
                    "setVoiceNumberEmergencyLocation", "cancelVoiceNumber", "listVoiceDialplans", "createVoiceDialplan", "updateVoiceDialplan", "deleteVoiceDialplan",
                    "assignVoiceDialplanNumbers", "listVoiceEmergencyLocations", "listVoiceCallFlows", "searchVoiceEmergencyAddress", "createVoiceEmergencyLocation",
                    "replaceVoiceEmergencyLocation", "deleteVoiceEmergencyLocation", "setVoiceEmergencyLocationLocId", "assignVoiceEmergencyLocationNumbers",
                    "matchVoiceEmergencyLocations")), names);
        } finally {
            ctx.close();
        }
    }

    @Test
    public void onlyTheSecretResponseCarriesAPasswordAndItIsFlaggedSensitive() throws Exception {
        String pkg = "org.apache.cloudstack.voice.numbers.api.response.";
        for (String r : new String[] {"VoiceTrunkResponse", "VoiceNumberResponse", "VoiceDialplanResponse", "VoiceEmergencyLocationResponse", "VoiceCallFlowResponse", "VoiceWriteResponse"}) {
            for (Field f : Class.forName(pkg + r).getDeclaredFields()) {
                String n = f.getName().toLowerCase();
                assertFalse(r + "." + n, n.contains("password") || n.contains("secret") || n.contains("token"));
            }
        }
        Field pw = Class.forName(pkg + "VoiceTrunkSecretResponse").getDeclaredField("password");
        assertTrue(pw.getAnnotation(Param.class).isSensitive());
        GenericApplicationContext ctx = context();
        ctx.refresh();
        try {
            for (Class<?> c : ctx.getBean(VoiceNumbersManagerImpl.class).getCommands()) {
                APICommand a = api(c);
                boolean returnsPassword = Arrays.asList("addVoiceTrunk", "rotateVoiceTrunkPassword", "revealVoiceTrunkPassword").contains(a.name());
                assertEquals(a.name(), returnsPassword, a.responseHasSensitiveInfo());
            }
        } finally {
            ctx.close();
        }
    }

    @Test
    public void configKeysDoNotClashWithCoresAndStreamsAreRegistered() {
        GenericApplicationContext ctx = context();
        ctx.refresh();
        SyncSchedulerImpl scheduler = (SyncSchedulerImpl) ctx.getBean(SyncScheduler.class);
        try {
            Set<String> seen = new HashSet<>();
            for (ConfigKey<?> k : ctx.getBean(VoiceCoreManagerImpl.class).getConfigKeys()) {
                seen.add(k.key());
            }
            ConfigKey<?>[] mine = ctx.getBean(VoiceNumbersManagerImpl.class).getConfigKeys();
            assertEquals(9, mine.length);
            for (ConfigKey<?> k : mine) {
                assertTrue("duplicate key " + k.key(), seen.add(k.key()));
                assertTrue(k.key(), k.key().startsWith("voice.sync.") || k.key().equals("voice.ipnd.locid.provider"));
            }
            assertEquals("300", NumbersConfig.RegistrationsInterval.defaultValue());
            assertEquals("86400", NumbersConfig.DidRoutingInterval.defaultValue());
            ctx.getBean(VoiceNumbersManagerImpl.class).start();
            assertTrue(scheduler.streams().containsAll(Arrays.asList("registrations", "trunks", "dids", "did_routing", "dialplans", "ipnd", "callflows", "teams")));
        } finally {
            scheduler.stop();
            ctx.close();
        }
    }
}
