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
package org.apache.cloudstack.halopsa.tickets;

import java.time.Instant;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.CreateResult;
import org.apache.cloudstack.halopsa.tickets.engine.TicketText;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;
import org.apache.cloudstack.halopsa.tickets.store.LinkStoreJdbc;
import org.apache.cloudstack.halopsa.tickets.store.SeedRules;
import org.apache.commons.lang3.StringUtils;

/** {@link TicketLinks} for the other lanes: one open ticket per dedupe key, shaped by the "Plugin-raised tickets" rule. */
public class TicketLinksImpl implements TicketLinks {
    @Inject
    private TicketsWiring wiring;

    private Rule pluginRule() {
        for (Rule r : wiring.rules().loadAll(null)) {
            if (SeedRules.PLUGIN_RULE.equals(r.getName())) {
                return r;
            }
        }
        throw new IllegalStateException("The \"" + SeedRules.PLUGIN_RULE + "\" rule is missing");
    }

    @Override
    public TicketRef openOrCorrelate(TicketIntent intent) {
        LinkStoreJdbc links = wiring.links();
        Link open = links.findOpen(intent.getDedupeKey());
        Instant now = Instant.now();
        if (open != null) {
            open.setOccurrenceCount(open.getOccurrenceCount() + 1).setLastSeen(now);
            links.update(open);
            return new TicketRef(open.getId(), open.getHaloTicketId());
        }
        Rule rule = pluginRule();
        Signal s = new Signal("plugin", null, intent.getOriginTag(), intent.getSummary(), intent.getDetails(), now);
        CreateResult r = wiring.ops().create(rule, new Target(intent.getHaloClientId(), null, intent.isCustomerVisible(), null), s, intent.getDedupeKey(), intent.getSummary(),
                TicketText.details(rule, s, now), intent.isCustomerVisible());
        Link l = links.insert(new Link().setDedupeKey(intent.getDedupeKey()).setHaloClientId(intent.getHaloClientId()).setRuleId(rule.getId())
                .setOrigin(StringUtils.defaultIfBlank(intent.getOriginTag(), "plugin")).setCustomerVisible(intent.isCustomerVisible()).setSummary(intent.getSummary())
                .setFirstSeen(now).setLastSeen(now).setHaloTicketId(r.getTicketId()).setCreateAttempts(1));
        return new TicketRef(l.getId(), l.getHaloTicketId());
    }

    @Override
    public void addNote(TicketRef ref, String note, boolean publicNote) {
        Link l = wiring.links().byId(ref.getLinkId());
        if (l != null) {
            wiring.ops().addNote(l, note, publicNote);
        }
    }

    @Override
    public void resolve(TicketRef ref, String reason) {
        LinkStoreJdbc links = wiring.links();
        Link l = links.byId(ref.getLinkId());
        if (l == null || !l.isOpen()) {
            return;
        }
        switch (wiring.ops().resolve(l, pluginRule(), reason)) {
            case RESOLVED:
            case DRY_RUN:
                l.setState(Link.RESOLVED_BY_PLUGIN).setResolved(Instant.now());
                break;
            case CLOSED_IN_HALO:
                l.setState(Link.CLOSED_IN_HALO).setResolved(Instant.now());
                break;
            case LEFT_OPEN_NOTED:
                l.setResolved(Instant.now());
                break;
            default:
                return;
        }
        links.update(l);
    }
}
