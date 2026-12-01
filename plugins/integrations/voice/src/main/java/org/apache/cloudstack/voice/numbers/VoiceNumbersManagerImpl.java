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
package org.apache.cloudstack.voice.numbers;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.voice.carrier.TrunkChange;
import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.numbers.NumbersOps.Result;
import org.apache.cloudstack.voice.numbers.NumbersStore.CallFlowRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DialplanRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DidRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.IpndRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.TrunkRow;
import org.apache.cloudstack.voice.numbers.api.command.AddVoiceTeamsDirectRoutingCmd;
import org.apache.cloudstack.voice.numbers.api.command.AddVoiceTeamsOperatorConnectCmd;
import org.apache.cloudstack.voice.numbers.api.command.AddVoiceTrunkCmd;
import org.apache.cloudstack.voice.numbers.api.command.AssignVoiceDialplanNumbersCmd;
import org.apache.cloudstack.voice.numbers.api.command.CancelVoiceNumberCmd;
import org.apache.cloudstack.voice.numbers.api.command.CancelVoiceTeamsDirectRoutingCmd;
import org.apache.cloudstack.voice.numbers.api.command.CreateVoiceDialplanCmd;
import org.apache.cloudstack.voice.numbers.api.command.AssignVoiceEmergencyLocationNumbersCmd;
import org.apache.cloudstack.voice.numbers.api.command.CreateVoiceEmergencyLocationCmd;
import org.apache.cloudstack.voice.numbers.api.command.DeleteVoiceDialplanCmd;
import org.apache.cloudstack.voice.numbers.api.command.DeleteVoiceEmergencyLocationCmd;
import org.apache.cloudstack.voice.numbers.api.command.EmergencyLocationSpecCmd;
import org.apache.cloudstack.voice.numbers.api.command.MatchVoiceEmergencyLocationsCmd;
import org.apache.cloudstack.voice.numbers.api.command.ReplaceVoiceEmergencyLocationCmd;
import org.apache.cloudstack.voice.numbers.api.command.SearchVoiceEmergencyAddressCmd;
import org.apache.cloudstack.voice.numbers.api.command.SetVoiceEmergencyLocationLocIdCmd;
import org.apache.cloudstack.voice.numbers.api.command.DeleteVoiceTrunkCmd;
import org.apache.cloudstack.voice.numbers.api.command.ListVoiceCallFlowsCmd;
import org.apache.cloudstack.voice.numbers.api.command.ListVoiceDialplansCmd;
import org.apache.cloudstack.voice.numbers.api.command.ListVoiceEmergencyLocationsCmd;
import org.apache.cloudstack.voice.numbers.api.command.ListVoiceNumbersCmd;
import org.apache.cloudstack.voice.numbers.api.command.ListVoiceTrunksCmd;
import org.apache.cloudstack.voice.numbers.api.command.RevealVoiceTrunkPasswordCmd;
import org.apache.cloudstack.voice.numbers.api.command.RotateVoiceTrunkPasswordCmd;
import org.apache.cloudstack.voice.numbers.api.command.SetVoiceNumberEmergencyLocationCmd;
import org.apache.cloudstack.voice.numbers.api.command.UpdateVoiceDialplanCmd;
import org.apache.cloudstack.voice.numbers.api.command.UpdateVoiceNumberCmd;
import org.apache.cloudstack.voice.numbers.api.command.UpdateVoiceNumberRoutingCmd;
import org.apache.cloudstack.voice.numbers.api.command.UpdateVoiceTeamsChannelsCmd;
import org.apache.cloudstack.voice.numbers.api.command.UpdateVoiceTrunkCmd;
import org.apache.cloudstack.voice.numbers.api.response.VoiceCallFlowResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceDialplanResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyAddressResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyLocationResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceNumberResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceTrunkResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceTrunkSecretResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceWriteResponse;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.TrunkCreated;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.user.Account;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.exception.CloudRuntimeException;

/**
 * The numbers lane's API layer (DESIGN 5.1, 5.2): the role rules (A, C, E, E[key] through {@code VoiceAccess}), the mapping of rows to responses
 * with the per-row capability flags the UI needs (a customer cannot read the domain's settings), the audit events, and the start of the streams.
 * Everything that talks to the carrier is in {@link NumbersOps} and {@link NumbersRouting}.
 */
public class VoiceNumbersManagerImpl extends ManagerBase implements VoiceNumbersService, Configurable {
    private static final Logger LOG = LogManager.getLogger(VoiceNumbersManagerImpl.class);

    @Inject
    private NumbersOps ops;
    @Inject
    private NumbersRouting routing;
    @Inject
    private NumbersStore store;
    @Inject
    private NumbersSync sync;
    @Inject
    private VoiceAccess access;
    @Inject
    private DomainDao domainDao;
    @Inject
    private HistoryService history;
    @Inject
    private AssignmentService assignments;
    @Inject
    private NumbersIpnd ipnd;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        return super.configure(name, params);
    }

    @Override
    public boolean start() {
        sync.start();
        return true;
    }

    @Override
    public boolean stop() {
        ipnd.stop();
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private Long uid() {
        return CallContext.current().getCallingUserId();
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(uid(), caller().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private void requireRoot() {
        if (!access.isRootAdmin()) {
            throw refuse("Only an administrator may do this");
        }
    }

    /** Rule E on a subject's domain; an unassigned subject (domain null) is administrator-only. */
    private void requireEdit(Long domain) {
        if (domain == null) {
            requireRoot();
        } else {
            access.requireEdit(domain);
        }
    }

    private void requireSwitch(Long domain, ConfigKey<Boolean> key) {
        if (domain == null) {
            requireRoot();
        } else {
            access.requireSwitch(domain, key);
        }
    }

    private boolean maySwitch(Long domain, ConfigKey<Boolean> key) {
        try {
            requireSwitch(domain, key);
            return true;
        } catch (ServerApiException e) {
            return false;
        }
    }

    private boolean mayEdit(Long domain) {
        try {
            requireEdit(domain);
            return true;
        } catch (ServerApiException e) {
            return false;
        }
    }

    private DomainVO requireDomain(String uuid) {
        DomainVO d = StringUtils.isBlank(uuid) ? null : domainDao.findByUuid(uuid);
        if (d == null) {
            throw refuse("Domain not found: " + uuid);
        }
        return d;
    }

    private Long domainIdFilter(String uuid) {
        return StringUtils.isBlank(uuid) ? null : requireDomain(uuid).getId();
    }

    private String domainUuid(Long id) {
        DomainVO d = id == null ? null : domainDao.findByIdIncludingRemoved(id);
        return d == null ? null : d.getUuid();
    }

    private String domainName(Long id) {
        DomainVO d = id == null ? null : domainDao.findByIdIncludingRemoved(id);
        return d == null ? null : d.getName();
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    private static List<String> splitList(String s) {
        if (s == null) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (String p : s.split(",")) {
            if (!p.trim().isEmpty()) {
                out.add(p.trim());
            }
        }
        return out;
    }

    private long offeringIdOf(String uuid) {
        if (!VoiceDb.tableExists("voice_offering")) {
            throw refuse("Voice offerings are not installed in this build");
        }
        VoiceDb.Row r = VoiceDb.queryOne("SELECT id FROM cloud.voice_offering WHERE uuid = ? AND removed IS NULL", uuid);
        if (r == null) {
            throw refuse("The offering was not found");
        }
        return r.lng("id", 0);
    }

    private static <T extends VoiceWriteResponse> T dry(T r, Result<?> res) {
        if (res.dryRun) {
            r.setDryRun(true);
            r.setMessage(res.message);
        }
        return r;
    }

    private String allowedCountries(Long domain) {
        return domain == null ? "AU" : StringUtils.defaultString(VoiceConfig.SelfServicePstnCountries.valueIn(domain));
    }

    private String allowedClasses(Long domain) {
        return domain == null ? String.join(",", DestinationRules.ALL_CLASSES) : StringUtils.defaultString(VoiceConfig.SelfServiceDestinations.valueIn(domain));
    }

    // ---------------------------------------------------------------- trunks

    private TrunkRow trunk(String uuid) {
        TrunkRow t = store.trunkByUuid(uuid);
        if (t == null) {
            throw refuse("Trunk not found");
        }
        return t;
    }

    private VoiceTrunkResponse trunkResponse(TrunkRow t) {
        Long domain = ops.domainOfTrunk(t);
        VoiceTrunkResponse r = new VoiceTrunkResponse();
        r.setId(t.uuid);
        r.setType(t.type);
        r.setCarrierid(t.carrierId);
        r.setSipuser(t.sipUser);
        r.setAlias(t.alias);
        r.setCallerid(t.cid);
        r.setSubnets(t.subnets);
        r.setIpauth(t.ipAuth);
        r.setChannellimit(t.channelLimit);
        r.setGeoip(t.geoip);
        r.setState(t.state);
        r.setRegstate(t.regState);
        r.setReguseragent(t.regAgent);
        r.setRegchecked(date(t.regChecked));
        r.setDomainid(domainUuid(domain));
        r.setDomain(domainName(domain));
        String[] off = store.currentOffering(t.id);
        if (off != null) {
            r.setOfferingid(off[0]);
            r.setOffering(off[1]);
        }
        r.setTeamsdomain(t.teamsDomain);
        r.setTeamstenant(t.teamsTenant);
        r.setParentsipuser(t.parentSipUser);
        r.setNumbers(String.join(",", store.numbersOnTrunk(t.id)));
        boolean sip = "sip".equals(t.type);
        r.setCanedit(sip && maySwitch(domain, VoiceConfig.SelfServiceTrunkEdit));
        r.setCancredentials(sip && maySwitch(domain, VoiceConfig.SelfServiceTrunkCredentials));
        r.setLastseen(date(t.lastSeen));
        return r;
    }

    @Override
    public List<VoiceTrunkResponse> listTrunks(String id, String domainId, String type, String keyword) {
        Long domainFilter = domainIdFilter(domainId);
        String q = StringUtils.defaultString(keyword).trim().toLowerCase(Locale.ROOT);
        List<VoiceTrunkResponse> out = new ArrayList<>();
        for (TrunkRow t : store.trunks()) {
            if (id != null && !id.equals(t.uuid) || type != null && !type.equals(t.type)) {
                continue;
            }
            Long domain = ops.domainOfTrunk(t);
            if (!access.mayRead(domain) || domainFilter != null && !domainFilter.equals(domain)) {
                continue;
            }
            if (!q.isEmpty() && !(StringUtils.defaultString(t.alias) + " " + StringUtils.defaultString(t.sipUser) + " " + String.join(" ", store.numbersOnTrunk(t.id))).toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            out.add(trunkResponse(t));
        }
        return out;
    }

    @Override
    public VoiceTrunkSecretResponse addTrunk(String domainId, String offeringId, String alias, String callerId, String subnets, String ipAuth, Integer channels, String geoip, String providerId) {
        requireRoot();
        DomainVO d = requireDomain(domainId);
        TrunkSpec s = new TrunkSpec();
        s.providerId = ops.defaultProvider(providerId);
        s.domainId = d.getId();
        s.type = "sip";
        s.offeringId = offeringIdOf(offeringId);
        s.alias = alias;
        s.callerId = callerId;
        s.subnets = splitList(subnets) == null ? new ArrayList<String>() : splitList(subnets);
        s.ipAuth = splitList(ipAuth) == null ? new ArrayList<String>() : splitList(ipAuth);
        s.channels = channels;
        s.geoipAllow = splitList(geoip) == null ? new ArrayList<String>() : splitList(geoip);
        s.actorUserId = uid();
        Result<TrunkCreated> res = ops.createTrunk(s);
        VoiceTrunkSecretResponse out = new VoiceTrunkSecretResponse();
        if (res.dryRun) {
            return dry(out, res);
        }
        TrunkCreated c = res.value;
        out.setId(c.trunk.uuid);
        out.setSipuser(c.trunk.sipUser);
        out.setType(c.trunk.type);
        out.setAlias(c.trunk.alias);
        out.setPassword(c.password());
        event(EVENT_TRUNK_CREATE, "Created SIP trunk " + c.trunk.sipUser + " for domain " + d.getName());
        return out;
    }

    @Override
    public VoiceTrunkResponse updateTrunk(String id, String alias, String callerId, String subnets, String ipAuth, Integer channels, String geoip, Boolean cidPrivacy, Boolean cidMask) {
        TrunkRow t = trunk(id);
        requireSwitch(ops.domainOfTrunk(t), VoiceConfig.SelfServiceTrunkEdit);
        TrunkChange c = new TrunkChange();
        c.alias = alias;
        c.callerId = callerId;
        c.subnets = splitList(subnets);
        c.ipAuth = splitList(ipAuth);
        c.channelLimit = channels;
        c.geoipAllow = splitList(geoip);
        c.cidPrivacy = cidPrivacy;
        c.cidMask = cidMask;
        Result<TrunkRow> res = ops.updateTrunk(t, c, uid());
        if (res.dryRun) {
            return dry(trunkResponse(t), res);
        }
        event(EVENT_TRUNK_UPDATE, "Updated SIP trunk " + t.sipUser);
        return trunkResponse(res.value);
    }

    private VoiceTrunkSecretResponse secret(TrunkRow t, String password) {
        VoiceTrunkSecretResponse out = new VoiceTrunkSecretResponse();
        out.setId(t.uuid);
        out.setSipuser(t.sipUser);
        out.setType(t.type);
        out.setAlias(t.alias);
        out.setPassword(password);
        return out;
    }

    @Override
    public VoiceTrunkSecretResponse rotateTrunkPassword(String id) {
        TrunkRow t = trunk(id);
        requireSwitch(ops.domainOfTrunk(t), VoiceConfig.SelfServiceTrunkCredentials);
        Result<String> res = ops.rotate(t, uid());
        if (res.dryRun) {
            return dry(secret(t, null), res);
        }
        event(EVENT_TRUNK_ROTATE, "Rotated the SIP password of trunk " + t.sipUser);
        return secret(t, res.value);
    }

    @Override
    public VoiceTrunkSecretResponse revealTrunkPassword(String id) {
        TrunkRow t = trunk(id);
        requireSwitch(ops.domainOfTrunk(t), VoiceConfig.SelfServiceTrunkCredentials);
        String pw = ops.fetchPassword(t);
        history.record("trunk", t.uuid, EVENT_TRUNK_REVEAL, "SIP password revealed", uid());
        event(EVENT_TRUNK_REVEAL, "Revealed the SIP password of trunk " + t.sipUser);
        return secret(t, pw);
    }

    @Override
    public String deleteTrunk(String id) {
        requireRoot();
        TrunkRow t = trunk(id);
        Result<Boolean> res = ops.deleteTrunk(t, uid());
        if (!res.dryRun) {
            event(EVENT_TRUNK_DELETE, "Deleted SIP trunk " + t.sipUser);
        }
        return res.message;
    }

    @Override
    public VoiceTrunkResponse addTeamsDr(String domainId, String offeringId, String sipTrunk, Integer channels, String alias) {
        requireRoot();
        DomainVO d = requireDomain(domainId);
        Result<TrunkRow> res = ops.addTeamsDr(d.getId(), offeringIdOf(offeringId), sipTrunk, channels == null ? 0 : channels, alias, uid());
        if (res.dryRun) {
            return dry(new VoiceTrunkResponse(), res);
        }
        event(EVENT_TEAMS_DR_ADD, "Added Teams Direct Routing " + res.value.carrierId + " on trunk " + sipTrunk + " for domain " + d.getName());
        return trunkResponse(res.value);
    }

    @Override
    public VoiceTrunkResponse updateTeamsChannels(String id, Integer channels) {
        requireRoot();
        TrunkRow t = trunk(id);
        Result<TrunkRow> res = ops.updateTeamsChannels(t, channels == null ? 0 : channels, uid());
        if (res.dryRun) {
            return dry(trunkResponse(t), res);
        }
        event(EVENT_TEAMS_DR_CHANNELS, "Set Teams Direct Routing " + t.carrierId + " to " + channels + " channels");
        return trunkResponse(res.value);
    }

    @Override
    public String cancelTeamsDr(String id) {
        requireRoot();
        TrunkRow t = trunk(id);
        Result<Boolean> res = ops.cancelTeamsDr(t, uid());
        if (!res.dryRun) {
            event(EVENT_TEAMS_DR_CANCEL, "Cancelled Teams Direct Routing " + t.carrierId);
        }
        return res.message;
    }

    @Override
    public VoiceTrunkResponse addTeamsOc(String domainId, String offeringId, String tenant) {
        requireRoot();
        DomainVO d = requireDomain(domainId);
        Result<TrunkRow> res = ops.addTeamsOc(d.getId(), offeringIdOf(offeringId), tenant, uid());
        if (res.dryRun) {
            return dry(new VoiceTrunkResponse(), res);
        }
        event(EVENT_TEAMS_OC_ADD, "Added Operator Connect tenant " + tenant + " for domain " + d.getName());
        return trunkResponse(res.value);
    }

    // ---------------------------------------------------------------- numbers

    private DidRow did(String uuid) {
        DidRow d = store.didByUuid(uuid);
        if (d == null) {
            throw refuse("Number not found");
        }
        return d;
    }

    private VoiceNumberResponse numberResponse(DidRow d) {
        Long domain = ops.domainOfDid(d);
        VoiceNumberResponse r = new VoiceNumberResponse();
        r.setId(d.uuid);
        r.setNumber(d.number);
        r.setKind(d.kind);
        r.setRangesize(d.rangeSize);
        r.setAlias(d.alias);
        r.setStatus(d.status);
        r.setFirstdestination(d.firstDestination);
        if (d.firstDestination != null && d.firstDestination.startsWith("DIALPLAN/")) {
            DialplanRow dp = store.dialplanByCarrierId(d.firstDestination.substring("DIALPLAN/".length()));
            if (dp != null) {
                r.setDestinationname(dp.name);
                r.setDestinationdialplanid(dp.uuid);
            }
        }
        r.setDestinations(StringUtils.defaultIfBlank(d.destinationsJson, "[]"));
        r.setDestinationsread(date(d.destinationsRead));
        if (d.ipndLocationId != null) {
            IpndRow l = store.ipndByCarrier(d.ipndLocationId);
            if (l != null) {
                r.setIpndlocationid(l.uuid);
                r.setIpndname(l.name);
                r.setIpndaddress(l.address);
            }
        }
        r.setDomainid(domainUuid(domain));
        r.setDomain(domainName(domain));
        Long trunkId = store.didTrunkAt(d.id, Instant.now());
        TrunkRow rt = trunkId == null ? null : store.trunkByIdAny(trunkId);
        r.setRatingtrunk(rt == null ? null : rt.sipUser);
        r.setUnrouted("api".equals(d.alias));
        r.setCanroute(mayEdit(domain));
        r.setCanipnd(maySwitch(domain, VoiceConfig.SelfServiceIpndEdit));
        r.setAllowedcountries(allowedCountries(domain));
        r.setAllowedclasses(allowedClasses(domain));
        r.setFreeform(access.isRootAdmin());
        return r;
    }

    @Override
    public List<VoiceNumberResponse> listNumbers(String id, String domainId, String keyword, Boolean details) {
        Long domainFilter = domainIdFilter(domainId);
        String q = StringUtils.defaultString(keyword).trim().toLowerCase(Locale.ROOT);
        List<VoiceNumberResponse> out = new ArrayList<>();
        for (DidRow d : store.dids()) {
            if (id != null && !id.equals(d.uuid)) {
                continue;
            }
            Long domain = ops.domainOfDid(d);
            if (!access.mayRead(domain) || domainFilter != null && !domainFilter.equals(domain)) {
                continue;
            }
            if (!q.isEmpty() && !(d.number + " " + StringUtils.defaultString(d.alias)).toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            DidRow row = d;
            if (id != null && Boolean.TRUE.equals(details) && NumbersRouting.stale(d, Instant.now())) {
                try {
                    row = routing.refresh(d, org.apache.cloudstack.voice.spi.CallPriority.USER_READ);
                } catch (CloudRuntimeException e) {
                    LOG.debug("Could not refresh the destinations of {}: {}", d.number, e.getMessage());
                }
            }
            out.add(numberResponse(row));
        }
        return out;
    }

    @Override
    public VoiceNumberResponse updateNumberRouting(String id, String destinationsJson) {
        DidRow d = did(id);
        Long domain = ops.domainOfDid(d);
        requireEdit(domain);
        List<Destination> list;
        try {
            list = NumbersJson.parse(destinationsJson);
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        Result<DidRow> res = routing.route(d, list, routing.context(domain, access.isRootAdmin()), uid());
        if (res.dryRun) {
            return dry(numberResponse(d), res);
        }
        event(EVENT_NUMBER_ROUTE, "Changed the routing of " + d.number + " to " + NumbersJson.summary(list));
        return numberResponse(res.value);
    }

    @Override
    public VoiceNumberResponse updateNumber(String id, String alias) {
        DidRow d = did(id);
        requireEdit(ops.domainOfDid(d));
        Result<DidRow> res = routing.setAlias(d, alias, uid());
        if (res.dryRun) {
            return dry(numberResponse(d), res);
        }
        event(EVENT_NUMBER_UPDATE, "Changed the alias of " + d.number);
        return numberResponse(res.value);
    }

    @Override
    public VoiceNumberResponse setEmergencyLocation(String id, String locationId) {
        DidRow d = did(id);
        requireSwitch(ops.domainOfDid(d), VoiceConfig.SelfServiceIpndEdit);
        IpndRow loc = store.ipndByUuid(locationId);
        if (loc == null) {
            throw refuse("Emergency location not found");
        }
        Result<DidRow> res = routing.setEmergencyLocation(d, loc, access.isRootAdmin(), uid());
        if (res.dryRun) {
            return dry(numberResponse(d), res);
        }
        event(EVENT_NUMBER_IPND, "Changed the emergency location of " + d.number);
        return numberResponse(res.value);
    }

    @Override
    public String cancelNumber(String id, String confirmation) {
        requireRoot();
        DidRow d = did(id);
        String typed = confirmation == null ? "" : confirmation.replaceAll("[^0-9]", "");
        if (!typed.equals(d.number == null ? "" : d.number.replaceAll("[^0-9]", ""))) {
            throw refuse("Type the number " + d.number + " to confirm. Cancelling a number cannot be undone.");
        }
        Result<Boolean> res = routing.cancel(d, uid());
        if (!res.dryRun) {
            event(EVENT_NUMBER_CANCEL, "Cancelled number " + d.number);
        }
        return res.message;
    }

    // ---------------------------------------------------------------- dialplans

    private DialplanRow dialplan(String uuid) {
        DialplanRow d = store.dialplanByUuid(uuid);
        if (d == null) {
            throw refuse("Dialplan not found");
        }
        return d;
    }

    private VoiceDialplanResponse dialplanResponse(DialplanRow d) {
        Long domain = ops.domainOfDialplan(d);
        VoiceDialplanResponse r = new VoiceDialplanResponse();
        r.setId(d.uuid);
        r.setCarrierid(d.carrierId);
        r.setName(d.name);
        r.setActive(d.active);
        r.setDestinations(StringUtils.defaultIfBlank(d.destinationsJson, "[]"));
        r.setDestinationseditable(d.editable);
        List<String> nums = new ArrayList<>();
        for (DidRow n : store.didsWithFirstDestination("DIALPLAN/" + d.carrierId)) {
            nums.add(n.number);
        }
        r.setNumbers(String.join(",", nums));
        r.setDomainid(domainUuid(domain));
        r.setDomain(domainName(domain));
        r.setCanedit(mayEdit(domain));
        r.setAllowedcountries(allowedCountries(domain));
        r.setAllowedclasses(allowedClasses(domain));
        r.setFreeform(access.isRootAdmin());
        return r;
    }

    @Override
    public List<VoiceDialplanResponse> listDialplans(String id, String domainId) {
        Long domainFilter = domainIdFilter(domainId);
        List<VoiceDialplanResponse> out = new ArrayList<>();
        for (DialplanRow d : store.dialplans()) {
            if (id != null && !id.equals(d.uuid)) {
                continue;
            }
            Long domain = ops.domainOfDialplan(d);
            if (access.mayRead(domain) && (domainFilter == null || domainFilter.equals(domain))) {
                out.add(dialplanResponse(d));
            }
        }
        return out;
    }

    @Override
    public VoiceDialplanResponse createDialplan(String domainId, String name, String providerId) {
        DomainVO dom = requireDomain(domainId);
        access.requireEdit(dom.getId());
        Result<DialplanRow> res = routing.createDialplan(dom.getId(), name, providerId, uid());
        if (res.dryRun) {
            return dry(new VoiceDialplanResponse(), res);
        }
        event(EVENT_DIALPLAN_CREATE, "Created dialplan " + name + " for domain " + dom.getName());
        return dialplanResponse(res.value);
    }

    @Override
    public VoiceDialplanResponse updateDialplan(String id, String name, Boolean active, String destinationsJson) {
        DialplanRow d = dialplan(id);
        Long domain = ops.domainOfDialplan(d);
        requireEdit(domain);
        List<Destination> list = null;
        if (destinationsJson != null) {
            try {
                list = NumbersJson.parse(destinationsJson);
            } catch (IllegalArgumentException e) {
                throw refuse(e.getMessage());
            }
        }
        Result<DialplanRow> res = routing.updateDialplan(d, name, active, list, routing.context(domain, access.isRootAdmin()), uid());
        if (res.dryRun) {
            return dry(dialplanResponse(d), res);
        }
        event(EVENT_DIALPLAN_UPDATE, "Updated dialplan " + d.name);
        return dialplanResponse(res.value);
    }

    @Override
    public String deleteDialplan(String id) {
        DialplanRow d = dialplan(id);
        requireEdit(ops.domainOfDialplan(d));
        Result<Boolean> res = routing.deleteDialplan(d, uid());
        if (!res.dryRun) {
            event(EVENT_DIALPLAN_DELETE, "Deleted dialplan " + d.name);
        }
        return res.message;
    }

    @Override
    public VoiceDialplanResponse assignDialplanNumbers(String id, String numbers, Boolean replaceDestinations) {
        if (!Boolean.TRUE.equals(replaceDestinations)) {
            throw refuse("replacedestinations=true is required: assigning numbers to a dialplan replaces all their other destinations");
        }
        DialplanRow d = dialplan(id);
        requireEdit(ops.domainOfDialplan(d));
        List<String> ns = splitList(numbers);
        Result<List<String>> res = routing.assignNumbers(d, ns == null ? new ArrayList<String>() : ns, access.isRootAdmin(), uid());
        if (res.dryRun) {
            return dry(dialplanResponse(d), res);
        }
        event(EVENT_DIALPLAN_ASSIGN, "Assigned " + res.value.size() + " number(s) to dialplan " + d.name + ", replacing their other destinations");
        return dialplanResponse(store.dialplanByUuid(d.uuid));
    }

    // ---------------------------------------------------------------- emergency locations and call flows

    @Override
    public List<VoiceEmergencyLocationResponse> listEmergencyLocations(String domainId) {
        return listEmergencyLocations(null, domainId, null, null);
    }

    private IpndRow location(String uuid) {
        IpndRow l = StringUtils.isBlank(uuid) ? null : store.ipndByUuid(uuid);
        if (l == null) {
            throw refuse("Emergency location not found");
        }
        return l;
    }

    static final long STALE_MS = 183L * 24 * 3600 * 1000;

    private VoiceEmergencyLocationResponse locationResponse(IpndRow l, Long domain, Map<String, Integer> locIds, Map<String, Integer> addresses, boolean admin) {
        VoiceEmergencyLocationResponse r = new VoiceEmergencyLocationResponse();
        r.setId(l.uuid);
        r.setCarrierid(l.carrierId);
        r.setName(l.name);
        r.setAddress(l.address);
        r.setMissingfields(l.missingFields);
        r.setDomainid(domainUuid(domain));
        r.setDomain(domainName(domain));
        r.setLocid(l.locId);
        r.setLocsource(l.locSource);
        r.setLocmatched(date(l.locMatchedAt));
        r.setAddressparts(l.addressJson);
        r.setContactname(l.contactName);
        r.setContactnumber(l.contactNumber);
        r.setListcode(l.listCode);
        r.setCarrierupdated(date(l.carrierUpdated));
        r.setUploaderrors(l.uploadErrors);
        List<String> nums = new ArrayList<>();
        java.util.Set<Long> domains = new java.util.HashSet<>();
        for (DidRow d : store.didsAtIpnd(l.carrierId)) {
            nums.add(d.number);
            Long dd = ops.domainOfDid(d);
            domains.add(dd == null ? -1L : dd);
        }
        r.setNumbers(String.join(",", nums));
        r.setNumbercount(nums.size());
        r.setUnused(nums.isEmpty());
        r.setShared(domains.size() > 1);
        r.setStale(l.carrierUpdated != null && System.currentTimeMillis() - l.carrierUpdated.toEpochMilli() > STALE_MS);
        boolean dup = (l.locId != null && locIds.getOrDefault(l.locId, 0) > 1) || addresses.getOrDefault(normAddress(l.address), 0) > 1;
        r.setDuplicate(dup);
        if (admin) {
            r.setMatchstate(l.matchState);
            r.setMatchcandidates(l.matchJson);
        }
        r.setCanedit(maySwitch(domain, VoiceConfig.SelfServiceIpndEdit));
        return r;
    }

    private static String normAddress(String a) {
        return a == null ? "" : a.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", " ").trim();
    }

    @Override
    public List<VoiceEmergencyLocationResponse> listEmergencyLocations(String id, String domainId, Boolean unmatched, Boolean unused) {
        Long domainFilter = domainIdFilter(domainId);
        List<IpndRow> all = store.ipndLocations();
        Map<String, Integer> locIds = new java.util.HashMap<>();
        Map<String, Integer> addresses = new java.util.HashMap<>();
        for (IpndRow l : all) {
            if (l.locId != null) {
                locIds.merge(l.locId, 1, Integer::sum);
            }
            if (StringUtils.isNotBlank(l.address)) {
                addresses.merge(normAddress(l.address), 1, Integer::sum);
            }
        }
        boolean admin = access.isRootAdmin();
        List<VoiceEmergencyLocationResponse> out = new ArrayList<>();
        for (IpndRow l : all) {
            if (id != null && !id.equals(l.uuid)) {
                continue;
            }
            Long domain = ops.domainOfIpnd(l);
            if (!access.mayRead(domain) || domainFilter != null && !domainFilter.equals(domain)) {
                continue;
            }
            if (Boolean.TRUE.equals(unmatched) && l.locId != null) {
                continue;
            }
            VoiceEmergencyLocationResponse r = locationResponse(l, domain, locIds, addresses, admin);
            if (Boolean.TRUE.equals(unused) && store.didsAtIpnd(l.carrierId).size() > 0) {
                continue;
            }
            out.add(r);
        }
        return out;
    }

    private static String describe(org.apache.cloudstack.voice.carrier.CarrierIpndCreate c) {
        if (!c.components()) {
            return "free text: " + c.rawAddress;
        }
        List<String> p = new ArrayList<>();
        for (String[] kv : new String[][] {{"unit", c.flatNumber}, {"level", c.levelNumber}, {"number", c.number}, {"street", c.street}, {"type", c.streetType},
            {"locality", c.locality}, {"state", c.state}, {"postcode", c.postcode}}) {
            if (StringUtils.isNotBlank(kv[1])) {
                p.add(kv[0] + "=" + kv[1]);
            }
        }
        return "components: " + String.join(", ", p);
    }

    private static String json(Map<String, String> m) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(m);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return "{}";
        }
    }

    @Override
    public List<VoiceEmergencyAddressResponse> searchEmergencyAddress(String query, String domainId, String locId) {
        Long dom = domainIdFilter(domainId);
        requireSwitch(dom, VoiceConfig.SelfServiceIpndEdit);
        List<VoiceEmergencyAddressResponse> out = new ArrayList<>();
        if (StringUtils.isNotBlank(locId)) {
            VoiceEmergencyAddressResponse r = new VoiceEmergencyAddressResponse();
            try {
                r.setLocid(IpndAddress.locId(locId));
            } catch (IllegalArgumentException e) {
                throw refuse(e.getMessage());
            }
            r.setSource("manual");
            r.setState("manual");
            r.setMessage("LocID format is valid. Type the address as free text; OTW validates it against the national address file when the location is created.");
            out.add(r);
            return out;
        }
        NumbersIpnd.Search s = ipnd.search(dom, query);
        for (org.apache.cloudstack.siteconnection.spi.AddressCandidate c : s.candidates) {
            VoiceEmergencyAddressResponse r = new VoiceEmergencyAddressResponse();
            r.setLocid(c.locId);
            r.setFormatted(c.formatted);
            r.setParts(json(c.parts));
            r.setSource(c.source);
            r.setState(s.state);
            if (!c.parts.isEmpty()) {
                r.setIpndpreview(describe(IpndAddress.fromParts(c.parts, c.formatted)));
            }
            out.add(r);
        }
        if (s.message != null || out.isEmpty()) {
            VoiceEmergencyAddressResponse r = new VoiceEmergencyAddressResponse();
            r.setState(s.state);
            r.setRetryafter(s.retryAfter > 0 ? s.retryAfter : null);
            r.setMessage(s.message != null ? s.message : "No candidate found; refine the address or enter the LocID by hand.");
            out.add(r);
        }
        return out;
    }

    private NumbersIpnd.Spec spec(EmergencyLocationSpecCmd c) {
        NumbersIpnd.Spec s = new NumbersIpnd.Spec();
        s.name = StringUtils.trimToNull(c.getName());
        s.locId = c.getLocId();
        s.locSource = StringUtils.trimToNull(c.getLocSource());
        if ("siteconnection".equals(s.locSource)) {
            s.locSource = "carbon";
        }
        if (StringUtils.isNotBlank(c.getParts())) {
            try {
                com.fasterxml.jackson.databind.JsonNode j = new com.fasterxml.jackson.databind.ObjectMapper().readTree(c.getParts());
                java.util.Iterator<Map.Entry<String, com.fasterxml.jackson.databind.JsonNode>> it = j.fields();
                while (it.hasNext()) {
                    Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> e = it.next();
                    if (!e.getValue().isNull() && !e.getValue().isContainerNode() && !e.getValue().asText().trim().isEmpty()) {
                        s.parts.put(e.getKey(), e.getValue().asText().trim());
                    }
                }
            } catch (java.io.IOException e) {
                throw refuse("parts must be the JSON object from searchVoiceEmergencyAddress");
            }
        }
        s.formatted = StringUtils.trimToNull(c.getFormatted());
        s.rawAddress = StringUtils.trimToNull(c.getAddress());
        s.contactName1 = StringUtils.trimToNull(c.getContactName());
        s.contactName2 = StringUtils.trimToNull(c.getContactName2());
        s.contactPhone = StringUtils.trimToNull(c.getContactPhone());
        s.findingName = StringUtils.trimToNull(c.getFindingName());
        s.otwAddress = StringUtils.trimToNull(c.getOtwAddress());
        s.actor = uid();
        if (!access.isRootAdmin() && s.parts.isEmpty()) {
            throw refuse("Pick an address from the search (free-text addresses are for administrators)");
        }
        if (!access.isRootAdmin() && s.findingName != null) {
            throw refuse("Only an administrator can list a location in the directory");
        }
        return s;
    }

    private VoiceEmergencyLocationResponse locationResponse(IpndRow l) {
        Map<String, Integer> none = new java.util.HashMap<>();
        return locationResponse(l, ops.domainOfIpnd(l), none, none, access.isRootAdmin());
    }

    @Override
    public VoiceEmergencyLocationResponse createEmergencyLocation(EmergencyLocationSpecCmd cmd, String domainId, String numbers, boolean allowDuplicate, String providerId,
            boolean validateOnly) {
        DomainVO dom = requireDomain(domainId);
        requireSwitch(dom.getId(), VoiceConfig.SelfServiceIpndEdit);
        NumbersIpnd.Spec s = spec(cmd);
        s.domainId = dom.getId();
        s.providerUuid = providerId;
        s.allowDuplicate = allowDuplicate;
        if (validateOnly) {
            Result<org.apache.cloudstack.voice.carrier.CarrierIpndCreated> v = ipnd.validateAddress(s);
            VoiceEmergencyLocationResponse r = new VoiceEmergencyLocationResponse();
            if (v.dryRun) {
                return dry(r, v);
            }
            List<String> c = new ArrayList<>();
            for (Map.Entry<String, String> e : v.value.candidates.entrySet()) {
                c.add((e.getKey().isEmpty() ? "" : "[" + e.getKey() + "] ") + e.getValue());
            }
            r.setMessage(c.isEmpty() ? "OTW offered no address to choose: " + String.join(" | ", v.value.trace) : "OTW validated the address to: " + String.join("; ", c));
            return r;
        }
        List<String> ns = splitList(numbers);
        s.numbers = ns == null ? new ArrayList<String>() : ns;
        Result<IpndRow> res = ipnd.create(s, access.isRootAdmin());
        if (res.dryRun) {
            return dry(new VoiceEmergencyLocationResponse(), res);
        }
        event(EVENT_IPND_CREATE, "Created emergency location " + res.value.carrierId + " '" + res.value.name + "' for domain " + dom.getName());
        return locationResponse(res.value);
    }

    @Override
    public VoiceEmergencyLocationResponse replaceEmergencyLocation(String id, EmergencyLocationSpecCmd cmd) {
        IpndRow old = location(id);
        requireSwitch(ops.domainOfIpnd(old), VoiceConfig.SelfServiceIpndEdit);
        NumbersIpnd.Spec s = spec(cmd);
        Result<IpndRow> res = ipnd.replace(old, s, access.isRootAdmin());
        if (res.dryRun) {
            return dry(locationResponse(old), res);
        }
        event(EVENT_IPND_REPLACE, "Replaced emergency location " + old.carrierId + " with " + res.value.carrierId);
        return locationResponse(res.value);
    }

    @Override
    public String deleteEmergencyLocation(String id) {
        requireRoot();
        IpndRow l = location(id);
        Result<Boolean> res = ipnd.delete(l, uid());
        if (!res.dryRun) {
            event(EVENT_IPND_DELETE, "Deleted emergency location " + l.carrierId + " '" + l.name + "'");
            return "Emergency location " + l.carrierId + " deleted";
        }
        return res.message;
    }

    @Override
    public VoiceEmergencyLocationResponse setEmergencyLocationLocId(String id, String locId, String source) {
        requireRoot();
        IpndRow l = ipnd.setLocId(location(id), locId, source, uid());
        event(EVENT_IPND_LOCID, "Set the LocID of emergency location " + l.carrierId + " to " + StringUtils.defaultString(l.locId, "none"));
        return locationResponse(l);
    }

    @Override
    public VoiceEmergencyLocationResponse assignEmergencyLocationNumbers(String id, String numbers) {
        IpndRow l = location(id);
        requireSwitch(ops.domainOfIpnd(l), VoiceConfig.SelfServiceIpndEdit);
        List<String> ns = splitList(numbers);
        Result<IpndRow> res = ipnd.assign(l, ns == null ? new ArrayList<String>() : ns, access.isRootAdmin(), uid());
        if (res.dryRun) {
            return dry(locationResponse(l), res);
        }
        event(EVENT_IPND_ASSIGN, "Moved " + ns + " to emergency location " + l.carrierId);
        return locationResponse(res.value);
    }

    @Override
    public String matchEmergencyLocations() {
        requireRoot();
        String job = ipnd.startMatch(uid());
        return "Bulk LocID match started (job " + job + "): one Carbon search per location without a LocID, paced by the lookup budget. Results appear on the Emergency Locations page.";
    }

    @Override
    public List<VoiceCallFlowResponse> listCallFlows(String domainId) {
        Long domainFilter = domainIdFilter(domainId);
        List<VoiceCallFlowResponse> out = new ArrayList<>();
        for (CallFlowRow f : store.callFlows()) {
            Long domain = assignments.resolve(SubjectType.CALLFLOW, f.carrierId, Instant.now());
            if (!access.mayRead(domain) || domainFilter != null && !domainFilter.equals(domain)) {
                continue;
            }
            VoiceCallFlowResponse r = new VoiceCallFlowResponse();
            r.setId(f.uuid);
            r.setCarrierid(f.carrierId);
            r.setName(f.name);
            r.setAssignednumbers(f.assignedNumbers);
            r.setActiveversion(f.activeVersion);
            r.setDomainid(domainUuid(domain));
            r.setDomain(domainName(domain));
            out.add(r);
        }
        return out;
    }

    // ---------------------------------------------------------------- PluggableService, Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>(Arrays.asList(ListVoiceTrunksCmd.class, AddVoiceTrunkCmd.class, UpdateVoiceTrunkCmd.class, RotateVoiceTrunkPasswordCmd.class,
                RevealVoiceTrunkPasswordCmd.class, DeleteVoiceTrunkCmd.class, AddVoiceTeamsDirectRoutingCmd.class, UpdateVoiceTeamsChannelsCmd.class,
                CancelVoiceTeamsDirectRoutingCmd.class, AddVoiceTeamsOperatorConnectCmd.class, ListVoiceNumbersCmd.class, UpdateVoiceNumberRoutingCmd.class,
                UpdateVoiceNumberCmd.class, SetVoiceNumberEmergencyLocationCmd.class, CancelVoiceNumberCmd.class, ListVoiceDialplansCmd.class, CreateVoiceDialplanCmd.class,
                UpdateVoiceDialplanCmd.class, DeleteVoiceDialplanCmd.class, AssignVoiceDialplanNumbersCmd.class, ListVoiceEmergencyLocationsCmd.class, ListVoiceCallFlowsCmd.class,
                SearchVoiceEmergencyAddressCmd.class, CreateVoiceEmergencyLocationCmd.class, ReplaceVoiceEmergencyLocationCmd.class, DeleteVoiceEmergencyLocationCmd.class,
                SetVoiceEmergencyLocationLocIdCmd.class, AssignVoiceEmergencyLocationNumbersCmd.class, MatchVoiceEmergencyLocationsCmd.class));
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return VoiceNumbersService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return NumbersConfig.all();
    }
}
