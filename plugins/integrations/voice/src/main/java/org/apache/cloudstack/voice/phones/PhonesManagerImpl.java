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
package org.apache.cloudstack.voice.phones;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.core.api.response.VoiceSecretResponse;
import org.apache.cloudstack.voice.phones.api.command.AddVoicePhoneCmd;
import org.apache.cloudstack.voice.phones.api.command.GetVoicePhoneRpsPinCmd;
import org.apache.cloudstack.voice.phones.api.command.ListVoicePhoneOptionsCmd;
import org.apache.cloudstack.voice.phones.api.command.ListVoicePhonesCmd;
import org.apache.cloudstack.voice.phones.api.command.MoveVoicePhoneCmd;
import org.apache.cloudstack.voice.phones.api.command.RebootVoicePhoneCmd;
import org.apache.cloudstack.voice.phones.api.command.RemoveVoicePhoneCmd;
import org.apache.cloudstack.voice.phones.api.command.ReprovisionVoicePhoneCmd;
import org.apache.cloudstack.voice.phones.api.command.UpdateVoicePhoneExtensionCmd;
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneExtensionOptionResponse;
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneModelResponse;
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneOptionsResponse;
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneResponse;
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneTemplateResponse;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.PbxDirectory;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.utils.component.ManagerBase;

/**
 * The deskphones lane (DESIGN 7.5, 18). Reading is open to every role that may see the PBX's domain; add, move, reprovision, reboot, remove and
 * the RPS PIN are Root Admin only; the extension change is Root Admin, or a Domain Admin of the PBX's domain when
 * {@code voice.selfservice.phone.extension} is on for it (D15). The PBX is the only system called (D9: no RPS from CloudStack).
 */
public class PhonesManagerImpl extends ManagerBase implements PhonesService, Configurable {
    private static final Logger LOG = LogManager.getLogger(PhonesManagerImpl.class);

    public static final ConfigKey<Integer> MoveWaitMinutes = new ConfigKey<>("Advanced", Integer.class, "voice.phones.move.wait.minutes", "30",
            "Minutes a moved deskphone may take to register on its new PBX before the move job ends TimedOut with the power-cycle advice.", true);

    @Inject
    private HistoryService history;
    @Inject
    private JobService jobs;
    @Inject
    private WriteGuard guard;
    @Inject
    private AssignmentService assignments;
    @Inject
    private LimitService limits;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private VoiceAccess access;
    @Inject
    private PbxDirectory pbxDirectory;
    @Inject
    private DomainDao domainDao;

    private final PhoneRow.Store store = new JdbcPhoneStore();
    private PhoneFlows flows;
    private PhoneInventory inventory;
    private PhoneOptions options;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        return true;
    }

    @Override
    public boolean start() {
        scheduler.register("phones", this::pbxIds, () -> Duration.ofSeconds(Math.max(0, VoiceConfig.YeastarPollInterval.value())), ctx -> {
            inventory().reconcile(ctx.target(), new YeastarPhones(pbxDirectory.get(ctx.target())));
            flows().settleMoves(ctx.target());
        });
        return true;
    }

    // ---------------------------------------------------------------- wiring

    private synchronized PhoneFlows flows() {
        if (flows == null) {
            flows = new PhoneFlows(store, id -> new YeastarPhones(pbxDirectory.get(id)), this::domainOfPbxId, guard, jobs, history, limits, Clock.systemUTC(), MoveWaitMinutes::value,
                    VoiceConfig.JobTimeoutSeconds::value, Thread::sleep);
        }
        return flows;
    }

    private synchronized PhoneOptions options() {
        if (options == null) {
            options = new PhoneOptions(id -> new YeastarPhones(pbxDirectory.get(id)), Clock.systemUTC());
        }
        return options;
    }

    private synchronized PhoneInventory inventory() {
        if (inventory == null) {
            inventory = new PhoneInventory(store, history, Clock.systemUTC());
        }
        return inventory;
    }

    private List<Long> pbxIds() {
        List<Long> ids = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT id FROM cloud.voice_pbx WHERE kind = 'yeastar_pse' AND removed IS NULL AND api_client_id_enc IS NOT NULL AND api_secret_enc IS NOT NULL "
                + "AND base_url IS NOT NULL AND setup_state IN ('none', 'completed')")) {
            ids.add(r.lng("id", 0));
        }
        return ids;
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private void requireRootAdmin() {
        if (!access.isRootAdmin()) {
            throw new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Root Admin may do this");
        }
    }

    private Long userId() {
        return CallContext.current().getCallingUserId();
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(userId(), CallContext.current().getCallingAccount().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- lookups

    private Row pbxByUuid(String uuid) {
        Row r = StringUtils.isBlank(uuid) ? null : VoiceDb.queryOne("SELECT id, uuid, name, kind, base_url FROM cloud.voice_pbx WHERE uuid = ? AND removed IS NULL", uuid);
        if (r == null) {
            throw refuse("PBX not found");
        }
        if (!"yeastar_pse".equals(r.str("kind"))) {
            throw refuse("Deskphones are managed on Yeastar PBXs only (this one is " + r.str("kind") + ")");
        }
        return r;
    }

    private Long domainOfPbxUuid(String pbxUuid) {
        OwnerRef o = assignments.owner(SubjectType.PBX, null, pbxUuid, Instant.now());
        return o == null ? null : o.domainId;
    }

    private Long domainOfPbxId(long pbxId) {
        Row r = VoiceDb.queryOne("SELECT uuid FROM cloud.voice_pbx WHERE id = ?", pbxId);
        return r == null ? null : domainOfPbxUuid(r.str("uuid"));
    }

    /** The domain of a phone is its PBX's domain; a phone on no PBX has none (Root Admin only). */
    private Long domainOfPhone(PhoneRow p) {
        return p.pbxId == null ? null : domainOfPbxId(p.pbxId);
    }

    private void invalidateOptions(Long pbxId) {
        if (pbxId != null) {
            options().invalidate(pbxId);
        }
    }

    private PhoneRow phone(String id) {
        PhoneRow p = StringUtils.isBlank(id) ? null : store.byUuid(id);
        if (p == null) {
            throw refuse("Phone not found");
        }
        return p;
    }

    private DomainVO requireDomain(String id) {
        DomainVO d = domainDao.findByUuid(id);
        if (d == null) {
            throw refuse("Domain not found: " + id);
        }
        return d;
    }

    private String domainName(Long id) {
        DomainVO d = id == null ? null : domainDao.findByIdIncludingRemoved(id);
        return d == null ? null : d.getName();
    }

    private String domainUuid(Long id) {
        DomainVO d = id == null ? null : domainDao.findByIdIncludingRemoved(id);
        return d == null ? null : d.getUuid();
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    // ---------------------------------------------------------------- list

    @Override
    public List<VoicePhoneResponse> listPhones(String id, String pbxId, String domainId, String state) {
        boolean removed = "Removed".equalsIgnoreCase(state);
        Long wantPbx = StringUtils.isBlank(pbxId) ? null : pbxByUuid(pbxId).lng("id");
        Long wantDomain = StringUtils.isBlank(domainId) ? null : requireDomain(domainId).getId();
        List<PhoneRow> rows = StringUtils.isNotBlank(id) ? new ArrayList<>() : store.all(removed);
        if (StringUtils.isNotBlank(id)) {
            PhoneRow one = store.byUuid(id);
            if (one != null) {
                rows.add(one);
            }
        }
        Map<Long, Row> pbxs = new HashMap<>();
        for (Row r : VoiceDb.query("SELECT id, uuid, name, kind, base_url FROM cloud.voice_pbx WHERE removed IS NULL")) {
            pbxs.put(r.lng("id", 0), r);
        }
        Map<String, String> newest = new HashMap<>();
        for (PhoneRow p : rows) {
            if (p.model != null && p.firmware != null && (newest.get(p.model) == null || PhoneRow.compareFirmware(p.firmware, newest.get(p.model)) > 0)) {
                newest.put(p.model, p.firmware);
            }
        }
        Map<Long, Long> domains = new HashMap<>();
        Map<Long, Boolean> mayEdit = new HashMap<>();
        List<VoicePhoneResponse> out = new ArrayList<>();
        for (PhoneRow p : rows) {
            if (StringUtils.isNotBlank(state) && !state.equalsIgnoreCase(p.state)) {
                continue;
            }
            if (wantPbx != null && !wantPbx.equals(p.pbxId)) {
                continue;
            }
            Row pbx = p.pbxId == null ? null : pbxs.get(p.pbxId);
            Long domain = null;
            if (pbx != null) {
                domain = domains.computeIfAbsent(p.pbxId, k -> domainOfPbxUuid(pbx.str("uuid")));
            }
            if (wantDomain != null && !wantDomain.equals(domain)) {
                continue;
            }
            if (!access.mayRead(domain)) {
                continue;
            }
            VoicePhoneResponse r = new VoicePhoneResponse();
            r.setId(p.uuid);
            r.setMac(p.mac);
            r.setVendor(p.vendor);
            r.setModel(p.model);
            r.setFirmware(p.firmware);
            r.setFirmwareOutdated(p.firmware != null && p.model != null && PhoneRow.compareFirmware(p.firmware, newest.get(p.model)) < 0);
            r.setTemplateName(p.templateName);
            if (pbx != null) {
                r.setPbxId(pbx.str("uuid"));
                r.setPbxName(pbx.str("name"));
                r.setPbxUrl(pbx.str("base_url"));
            }
            r.setDomainId(domainUuid(domain));
            r.setDomainName(domainName(domain));
            r.setExtension(p.extNumber);
            r.setExtensionName(p.extName);
            r.setProvisioningMethod(p.method);
            r.setRegStatus(p.regStatus);
            r.setState(p.state);
            r.setLastSeen(date(p.lastSeen));
            r.setFirstSeen(date(p.firstSeen));
            r.setCanChangeExtension(domain != null && !PhoneRow.REMOVED.equals(p.state) && mayEdit.computeIfAbsent(domain, this::mayChangeExtension));
            out.add(r);
        }
        return out;
    }

    private boolean mayChangeExtension(long domainId) {
        try {
            access.requireSwitch(domainId, VoiceConfig.SelfServicePhoneExtension);
            return true;
        } catch (ServerApiException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- form options

    /**
     * Read-only: what the Add, Move and Change-extension forms offer for one PBX. Root Admin, or a Domain Admin of the PBX's domain when the
     * extension switch is on for it (the same rule as the extension change itself).
     */
    @Override
    public VoicePhoneOptionsResponse listPhoneOptions(String pbxId, String model) {
        Row pbx = pbxByUuid(pbxId);
        Long domain = domainOfPbxUuid(pbx.str("uuid"));
        if (domain == null) {
            requireRootAdmin();
        } else {
            access.requireSwitch(domain, VoiceConfig.SelfServicePhoneExtension);
        }
        PhoneOptions.Result o;
        try {
            o = options().read(pbx.lng("id", 0), model);
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        } catch (RuntimeException e) {
            throw refuse(YeastarPhones.message(e));
        }
        VoicePhoneOptionsResponse r = new VoicePhoneOptionsResponse();
        r.setPbxId(pbx.str("uuid"));
        List<VoicePhoneModelResponse> models = new ArrayList<>();
        for (YeastarPhones.ModelOpt m : o.models) {
            VoicePhoneModelResponse x = new VoicePhoneModelResponse();
            x.setModel(m.value);
            x.setType(m.type);
            models.add(x);
        }
        r.setModels(models);
        List<VoicePhoneExtensionOptionResponse> exts = new ArrayList<>();
        for (PhoneOptions.Ext e : o.extensions) {
            VoicePhoneExtensionOptionResponse x = new VoicePhoneExtensionOptionResponse();
            x.setNumber(e.number);
            x.setName(e.name);
            x.setPhones(e.phones);
            x.setPhoneModels(String.join(", ", e.phoneModels));
            exts.add(x);
        }
        r.setExtensions(exts);
        if (o.model != null) {
            r.setModel(o.model);
            r.setMethods(o.methods);
            List<VoicePhoneTemplateResponse> tpls = new ArrayList<>();
            for (YeastarPhones.TemplateOpt t : o.templates) {
                VoicePhoneTemplateResponse x = new VoicePhoneTemplateResponse();
                x.setTemplateId(t.id);
                x.setName(t.name);
                tpls.add(x);
            }
            r.setTemplates(tpls);
        }
        return r;
    }

    // ---------------------------------------------------------------- actions

    @Override
    public String addPhone(String pbxId, String mac, String model, String extension, String method, String template) {
        requireRootAdmin();
        Row pbx = pbxByUuid(pbxId);
        try {
            return flows().add(pbx.lng("id", 0), mac, model, extension, method, template, userId()).message;
        } finally {
            options().invalidate(pbx.lng("id", 0));
        }
    }

    @Override
    public String updateExtension(String id, String extension, boolean reboot) {
        PhoneRow p = phone(id);
        Long domain = domainOfPhone(p);
        if (domain == null) {
            requireRootAdmin();
        } else {
            access.requireSwitch(domain, VoiceConfig.SelfServicePhoneExtension);
        }
        try {
            return flows().changeExtension(p, extension, reboot, userId()).message;
        } finally {
            invalidateOptions(p.pbxId);
        }
    }

    @Override
    public String movePhone(String id, String pbxId, String extension, String method, boolean reboot) {
        requireRootAdmin();
        PhoneRow p = phone(id);
        long target = pbxByUuid(pbxId).lng("id", 0);
        Long from = p.pbxId;
        try {
            return flows().move(p, target, extension, method, reboot, userId()).message;
        } finally {
            invalidateOptions(from);
            options().invalidate(target);
        }
    }

    @Override
    public String reprovisionPhone(String id) {
        requireRootAdmin();
        return flows().reprovision(phone(id), userId()).message;
    }

    @Override
    public String rebootPhone(String id) {
        requireRootAdmin();
        return flows().reboot(phone(id), userId()).message;
    }

    @Override
    public String removePhone(String id, String confirmation) {
        requireRootAdmin();
        return flows().remove(phone(id), confirmation, userId()).message;
    }

    @Override
    public VoiceSecretResponse getRpsPin(String id) {
        requireRootAdmin();
        PhoneRow p = phone(id);
        if (p.pbxId == null || p.pbxPhoneId == null) {
            throw refuse("This phone is not on a PBX");
        }
        String pin;
        try {
            pin = new YeastarPhones(pbxDirectory.get(p.pbxId)).get(p.pbxPhoneId).rpsPin;
        } catch (RuntimeException e) {
            throw refuse(YeastarPhones.message(e));
        }
        if (StringUtils.isBlank(pin)) {
            throw refuse("The PBX has no RPS PIN for this phone (only legacy Yealink models need one)");
        }
        // the value goes only into the response; the event and History row say who read it, never what
        event(EVENT_PIN_READ, "Read the RPS PIN of phone " + p.mac);
        history.record("phone", p.uuid, EVENT_PIN_READ, "RPS PIN read", userId());
        VoiceSecretResponse r = new VoiceSecretResponse();
        r.setValue(pin);
        return r;
    }

    // ---------------------------------------------------------------- hooks for the history and jobs tabs

    /** History and Jobs visibility: the PBX's domain (a phone between PBXs has none: Root Admin only). */
    public Long domainOf(String resourceType, String resourceUuid) {
        if (!"phone".equals(resourceType)) {
            return null;
        }
        PhoneRow p = store.byUuid(resourceUuid);
        return p == null ? null : domainOfPhone(p);
    }

    public void refreshMoveJob(String jobUuid) {
        flows().refreshMove(jobUuid);
    }

    // ---------------------------------------------------------------- PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListVoicePhonesCmd.class);
        cmds.add(ListVoicePhoneOptionsCmd.class);
        cmds.add(AddVoicePhoneCmd.class);
        cmds.add(UpdateVoicePhoneExtensionCmd.class);
        cmds.add(MoveVoicePhoneCmd.class);
        cmds.add(ReprovisionVoicePhoneCmd.class);
        cmds.add(RebootVoicePhoneCmd.class);
        cmds.add(RemoveVoicePhoneCmd.class);
        cmds.add(GetVoicePhoneRpsPinCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return PhonesService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {MoveWaitMinutes};
    }
}
