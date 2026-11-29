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
package org.apache.cloudstack.voice.ordering;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierPorting;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.ordering.api.command.CancelVoiceNumberCmd;
import org.apache.cloudstack.voice.ordering.api.command.FinishVoiceOrderCmd;
import org.apache.cloudstack.voice.ordering.api.command.LinkVoicePortCmd;
import org.apache.cloudstack.voice.ordering.api.command.ListVoiceOrderLocationsCmd;
import org.apache.cloudstack.voice.ordering.api.command.ListVoiceOrdersCmd;
import org.apache.cloudstack.voice.ordering.api.command.ListVoicePortsCmd;
import org.apache.cloudstack.voice.ordering.api.command.ListVoiceSuburbsCmd;
import org.apache.cloudstack.voice.ordering.api.command.OrderVoiceNumbersCmd;
import org.apache.cloudstack.voice.ordering.api.command.QuoteVoiceNumbersCmd;
import org.apache.cloudstack.voice.ordering.api.response.VoiceOrderLocationResponse;
import org.apache.cloudstack.voice.ordering.api.response.VoiceOrderResponse;
import org.apache.cloudstack.voice.ordering.api.response.VoicePortResponse;
import org.apache.cloudstack.voice.ordering.api.response.VoiceSuburbResponse;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.utils.component.ManagerBase;

/**
 * The ordering lane (DESIGN 5.2, 14): suburb and location search, quotes (free), orders (billable, admin only, async), finish-order, the
 * read-only port mirror and its 15-minute sync, linking a port to a domain, and cancelling a number. Customers only ever read ports of
 * their own domain; every other command is Root Admin only and fails closed in code as well as through {@code authorized}.
 */
public class OrderingManagerImpl extends ManagerBase implements OrderingService, Configurable {
    private static final Logger LOG = LogManager.getLogger(OrderingManagerImpl.class);
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Integer> PortsInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.ports.interval", "900",
            "Seconds between OTW number-port syncs (the active list; the inactive and completed lists once a day). 0 disables the stream.", true);

    @Inject
    private ProviderStore providers;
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
    private VoiceAlerts alerts;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private VoiceAccess access;
    @Inject
    private DomainDao domainDao;
    @Autowired(required = false)
    private List<VoiceCarrierDriver> drivers;
    @Autowired(required = false)
    private List<VoiceNumberService> numberServices;

    private final OrderRow.Repo orders = new JdbcOrderRepo();
    private final PortRow.Repo ports = new JdbcPortRepo();
    private OrderFlow orderFlow;
    private PortFlow portFlow;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        return true;
    }

    @Override
    public boolean start() {
        scheduler.register("ports", () -> providers.enabledIds(), () -> Duration.ofSeconds(Math.max(0, PortsInterval.value())), ctx -> {
            VoiceProvider p = providers.load(ctx.target());
            if (p == null) {
                return;
            }
            String today = LocalDate.now(ZoneOffset.UTC).toString();
            boolean full = !today.equals(ctx.cursor());
            portFlow().sync(p.id, porting(p), full);
            if (full) {
                ctx.setCursor(today);
            }
        });
        return true;
    }

    // ---------------------------------------------------------------- wiring

    private synchronized OrderFlow orderFlow() {
        if (orderFlow == null) {
            orderFlow = new OrderFlow(orders, guard, jobs, history, assignments, limits, numberService(), () -> VoiceConfig.JobTimeoutSeconds.value(), Clock.systemUTC(),
                    Thread::sleep);
        }
        return orderFlow;
    }

    private synchronized PortFlow portFlow() {
        if (portFlow == null) {
            portFlow = new PortFlow(ports, history, assignments, numberService(), alerts, Clock.systemUTC());
        }
        return portFlow;
    }

    private VoiceNumberService numberService() {
        return numberServices == null || numberServices.isEmpty() ? null : numberServices.get(0);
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

    private void event(String type, String description, boolean ok) {
        try {
            ActionEventUtils.onCompletedActionEvent(userId(), CallContext.current().getCallingAccount().getId(), ok ? EventVO.LEVEL_INFO : EventVO.LEVEL_ERROR, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private VoiceProvider provider(String uuid) {
        VoiceProvider p = null;
        if (StringUtils.isNotBlank(uuid)) {
            p = providers.loadByUuid(uuid);
        } else {
            List<Long> ids = providers.enabledIds();
            if (!ids.isEmpty()) {
                p = providers.load(ids.get(0));
            }
        }
        if (p == null) {
            throw refuse("No Voice provider" + (StringUtils.isBlank(uuid) ? " is enabled" : " with that ID"));
        }
        return p;
    }

    private VoiceCarrierDriver driver(VoiceProvider p) {
        for (VoiceCarrierDriver d : drivers == null ? new ArrayList<VoiceCarrierDriver>() : drivers) {
            if (d.type().equals(p.type)) {
                return d;
            }
        }
        throw refuse("No carrier driver for type " + p.type);
    }

    private CarrierPorting porting(VoiceProvider p) {
        try {
            return driver(p).porting(p);
        } catch (UnsupportedOperationException e) {
            throw refuse("Ports are not supported by this carrier");
        }
    }

    private OrderFlow.Carrier carrier(VoiceProvider p) {
        VoiceCarrierDriver d = driver(p);
        CarrierNumbers numbers = null;
        try {
            numbers = d.numbers(p);
        } catch (UnsupportedOperationException e) {
            LOG.debug("No numbers facet: {}", e.getMessage());
        }
        try {
            return new OrderFlow.Carrier(p.id, d.ordering(p), numbers);
        } catch (UnsupportedOperationException e) {
            throw refuse("Ordering is not supported by this carrier");
        }
    }

    private DomainVO requireDomain(String id) {
        DomainVO d = StringUtils.isBlank(id) ? null : domainDao.findByUuid(id);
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

    // ---------------------------------------------------------------- search

    @Override
    public List<VoiceSuburbResponse> listSuburbs(String term, String providerId) {
        requireRootAdmin();
        if (StringUtils.length(StringUtils.trim(term)) < 2) {
            throw refuse("Type at least 2 characters of the suburb or postcode");
        }
        List<VoiceSuburbResponse> out = new ArrayList<>();
        for (Map<String, String> s : carrier(provider(providerId)).ordering.suburbLookup(term.trim())) {
            VoiceSuburbResponse r = new VoiceSuburbResponse();
            r.setValue(s.get("value"));
            r.setSzu(s.get("szu"));
            out.add(r);
        }
        return out;
    }

    @Override
    public List<VoiceOrderLocationResponse> listLocations(String search, String providerId) {
        requireRootAdmin();
        List<VoiceOrderLocationResponse> out = new ArrayList<>();
        for (Map<String, String> l : carrier(provider(providerId)).ordering.emergencyLocations(search)) {
            VoiceOrderLocationResponse r = new VoiceOrderLocationResponse();
            r.setId(l.get("id"));
            r.setText(l.get("text"));
            r.setMissingFields(l.get("missing"));
            out.add(r);
        }
        return out;
    }

    // ---------------------------------------------------------------- orders

    private VoiceOrderResponse toResponse(OrderRow o, String message) {
        VoiceOrderResponse r = new VoiceOrderResponse();
        r.setId(o.uuid);
        r.setKind(o.kind);
        r.setDomainId(domainUuid(o.domainId));
        r.setDomainName(domainName(o.domainId));
        r.setState(o.state);
        r.setSuburb(o.suburb);
        r.setLocationId(o.ipndLocationId);
        r.setLocationName(o.ipndLocationName);
        r.setRangeSize(o.rangeSize);
        r.setPricePerMonth(o.priceMonth);
        r.setSetupFee(o.setupFee);
        r.setQuoteExpires(date(o.quoteExpires));
        r.setNumbers(o.numbers);
        r.setRouting(o.routingJson);
        r.setJobId(o.jobUuid);
        r.setError(o.error);
        r.setCreated(date(o.created));
        r.setMessage(message);
        return r;
    }

    @Override
    public VoiceOrderResponse quote(String kind, String domainId, String suburb, String locationId, Integer rangeSize, String providerId) {
        requireRootAdmin();
        DomainVO d = requireDomain(domainId);
        VoiceProvider p = provider(providerId);
        String locationName = null;
        if (StringUtils.isNotBlank(locationId)) {
            for (Map<String, String> l : carrier(p).ordering.emergencyLocations("")) {
                if (locationId.equals(l.get("id"))) {
                    locationName = l.get("text");
                }
            }
        }
        OrderRow o = orderFlow().quote(carrier(p), StringUtils.trimToEmpty(kind).toLowerCase(), d.getId(), suburb, locationId, locationName, rangeSize == null ? 1 : rangeSize, userId());
        return toResponse(o, null);
    }

    @Override
    public VoiceOrderResponse order(String quoteId, String confirmedPrice, String routingJson) {
        requireRootAdmin();
        OrderRow q = orders.find(quoteId);
        if (q == null) {
            throw refuse("Quote not found");
        }
        VoiceProvider p = providers.load(q.providerId);
        if (p == null) {
            throw refuse("The provider of this quote no longer exists");
        }
        OrderRow o;
        try {
            o = orderFlow().order(carrier(p), quoteId, confirmedPrice, OrderFlow.parseRouting(routingJson), userId());
        } catch (ServerApiException e) {
            event(EVENT_ORDER_SUBMIT, "Order " + quoteId + " not completed: " + e.getDescription(), false);
            throw e;
        }
        boolean sent = !OrderRow.QUOTED.equals(o.state);
        event(EVENT_ORDER_SUBMIT, (sent ? "Ordered " : "Dry run, not ordered: ") + o.rangeSize + " " + o.kind + " number(s) for domain " + domainName(o.domainId) + " at $" + o.priceMonth
                + "/month (GST incl.), state " + o.state, true);
        return toResponse(o, sent ? null : "Dry run: nothing was sent to the carrier");
    }

    @Override
    public VoiceOrderResponse finishOrder(String orderId, String routingJson) {
        requireRootAdmin();
        OrderRow cur = orders.find(orderId);
        if (cur == null) {
            throw refuse("Order not found");
        }
        VoiceProvider p = providers.load(cur.providerId);
        if (p == null) {
            throw refuse("The provider of this order no longer exists");
        }
        OrderRow o;
        try {
            o = orderFlow().finishOrder(carrier(p), orderId, OrderFlow.parseRouting(routingJson), userId());
        } catch (ServerApiException e) {
            event(EVENT_ORDER_FINISH, "Order " + orderId + " not finished: " + e.getDescription(), false);
            throw e;
        }
        event(EVENT_ORDER_FINISH, "Order " + orderId + " is " + o.state + (o.numbers == null ? "" : ": " + o.numbers), true);
        return toResponse(o, null);
    }

    @Override
    public List<VoiceOrderResponse> listOrders(String id, String domainId, String state) {
        requireRootAdmin();
        List<VoiceOrderResponse> out = new ArrayList<>();
        if (StringUtils.isNotBlank(id)) {
            OrderRow o = orders.find(id);
            if (o != null) {
                out.add(toResponse(o, null));
            }
            return out;
        }
        Long domain = StringUtils.isBlank(domainId) ? null : requireDomain(domainId).getId();
        for (OrderRow o : orders.list(domain, StringUtils.trimToNull(state))) {
            out.add(toResponse(o, null));
        }
        return out;
    }

    // ---------------------------------------------------------------- number cancel

    @Override
    public String cancelNumber(String number, String confirmation, String providerId) {
        requireRootAdmin();
        VoiceProvider p = provider(providerId);
        try {
            String msg = orderFlow().cancelNumber(carrier(p), number, confirmation, userId());
            event(EVENT_NUMBER_CANCEL, "Number " + number + ": " + msg, true);
            return msg;
        } catch (ServerApiException e) {
            event(EVENT_NUMBER_CANCEL, "Number " + number + " not cancelled: " + e.getDescription(), false);
            throw e;
        }
    }

    // ---------------------------------------------------------------- ports (D17)

    private VoicePortResponse toResponse(PortRow p, boolean admin) {
        VoicePortResponse r = new VoicePortResponse();
        r.setId(p.uuid);
        r.setCarrierPortId(p.carrierPortId);
        r.setNumbers(p.numbers);
        r.setStatus(p.status);
        r.setListState(p.listState);
        r.setPortType(p.portType);
        r.setPortDate(p.portDate);
        r.setLastUpdated(p.carrierUpdated);
        r.setDomainId(domainUuid(p.domainId));
        r.setDomainName(domainName(p.domainId));
        r.setStatusChanged(date(p.statusChanged));
        r.setTimeline(PortFlow.timeline(p.timelineJson, admin).isEmpty() ? null : timelineText(p.timelineJson, admin));
        if (admin) {
            r.setDescription(p.description);
            r.setLosingCarrier(p.losingCarrier);
            r.setFollowupDate(p.followupDate);
            r.setCompletionRouting(p.completionRoutingJson);
            r.setCompletionApplied(date(p.completionApplied));
        }
        return r;
    }

    private static String timelineText(String json, boolean admin) {
        com.fasterxml.jackson.databind.node.ArrayNode a = new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
        for (Map<String, String> m : PortFlow.timeline(json, admin)) {
            com.fasterxml.jackson.databind.node.ObjectNode o = a.addObject();
            m.forEach(o::put);
        }
        return a.toString();
    }

    @Override
    public List<VoicePortResponse> listPorts(String id, String domainId, String state, boolean details) {
        boolean admin = access.isRootAdmin();
        Long domain = StringUtils.isBlank(domainId) ? null : requireDomain(domainId).getId();
        List<PortRow> rows;
        if (StringUtils.isNotBlank(id)) {
            PortRow one = ports.findByUuid(id);
            rows = new ArrayList<>();
            if (one != null) {
                rows.add(one);
            }
        } else {
            rows = ports.list(domain);
        }
        List<VoicePortResponse> out = new ArrayList<>();
        for (PortRow p : rows) {
            // an unlinked port has no domain: Root Admin only (mayRead(null) says the same)
            if (!admin && !access.mayRead(p.domainId)) {
                continue;
            }
            if (StringUtils.isNotBlank(state) && !state.equals(p.listState)) {
                continue;
            }
            if (details && StringUtils.isNotBlank(id) && portFlow().stale(p)) {
                try {
                    portFlow().refreshTimeline(p, porting(provider(null)));
                } catch (RuntimeException e) {
                    LOG.debug("Port {} timeline not refreshed: {}", p.carrierPortId, e.getMessage());
                }
            }
            out.add(toResponse(p, admin));
        }
        return out;
    }

    @Override
    public VoicePortResponse linkPort(String id, String domainId, String routingJson) {
        requireRootAdmin();
        PortRow p = ports.findByUuid(id);
        if (p == null) {
            throw refuse("Port not found");
        }
        DomainVO d = requireDomain(domainId);
        List<Destination> routing = OrderFlow.parseRouting(routingJson);
        OrderFlow.validateRouting(routing);
        p.domainId = d.getId();
        p.completionRoutingJson = routing.isEmpty() ? null : routingJson;
        ports.saveLink(p);
        history.record("port", p.uuid, EVENT_PORT_LINK, "Linked to domain " + d.getName() + (routing.isEmpty() ? "" : ", completion routing set"), userId());
        event(EVENT_PORT_LINK, "Port " + p.carrierPortId + " linked to domain " + d.getName(), true);
        return toResponse(p, true);
    }

    // ---------------------------------------------------------------- PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListVoiceSuburbsCmd.class);
        cmds.add(ListVoiceOrderLocationsCmd.class);
        cmds.add(QuoteVoiceNumbersCmd.class);
        cmds.add(OrderVoiceNumbersCmd.class);
        cmds.add(FinishVoiceOrderCmd.class);
        cmds.add(ListVoiceOrdersCmd.class);
        cmds.add(ListVoicePortsCmd.class);
        cmds.add(LinkVoicePortCmd.class);
        cmds.add(CancelVoiceNumberCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return OrderingService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {PortsInterval};
    }

    // ---------------------------------------------------------------- hooks for the history and jobs tabs

    /** History and Jobs visibility: an order's domain, a port's linked domain (an unlinked port has none: Root Admin only). */
    public Long domainOf(String resourceType, String resourceUuid) {
        if ("order".equals(resourceType)) {
            OrderRow o = orders.find(resourceUuid);
            return o == null ? null : o.domainId;
        }
        if ("port".equals(resourceType)) {
            PortRow p = ports.findByUuid(resourceUuid);
            return p == null ? null : p.domainId;
        }
        return null;
    }

    /** Re-reads an order job that timed out: when the numbers are visible now, they are assigned and routed. Never throws. */
    public void refreshOrderJob(String jobUuid) {
        try {
            OrderRow o = orders.findByJob(jobUuid);
            if (o == null || !OrderRow.TIMEDOUT.equals(o.state)) {
                return;
            }
            VoiceProvider p = providers.load(o.providerId);
            if (p == null) {
                return;
            }
            orderFlow().complete(carrier(p), o, jobUuid, OrderFlow.parseRouting(o.routingJson), 0, null);
        } catch (RuntimeException e) {
            LOG.debug("Order job {} not refreshed: {}", jobUuid, e.getMessage());
        }
    }
}
