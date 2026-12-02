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
package org.apache.cloudstack.unifios.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.unifios.core.ControllerHistory;
import org.apache.cloudstack.unifios.core.ControllerRow;
import org.apache.cloudstack.unifios.core.OfferingRow;

/** An in-memory {@link ControllerHistory} for the billing tests. */
final class Hist implements ControllerHistory {
    final List<ControllerRow> controllers = new ArrayList<>();
    final List<EventRow> events = new ArrayList<>();
    final List<OfferingRow> offerings = new ArrayList<>();
    private long eventId = 0;

    Hist() {
        offering(1, "Small", "small", "20");
        offering(2, "Medium", "medium", "30");
        offering(3, "Large", "large", "40");
    }

    OfferingRow offering(long id, String name, String meter, String price) {
        OfferingRow o = new OfferingRow();
        o.id = id;
        o.name = name;
        o.meterKey = meter;
        o.priceMonthlyEx = new BigDecimal(price);
        offerings.add(o);
        return o;
    }

    ControllerRow controller(long id, String name, long domain, long offering) {
        ControllerRow c = new ControllerRow();
        c.id = id;
        c.name = name;
        c.domainId = domain;
        c.offeringId = offering;
        c.state = "active";
        c.created = Instant.parse("2020-01-01T00:00:00Z");
        controllers.add(c);
        return c;
    }

    Hist ev(long controller, String type, String at) {
        events.add(new EventRow(++eventId, controller, Instant.parse(at), type, type));
        return this;
    }

    @Override
    public List<ControllerRow> controllers() {
        return controllers;
    }

    @Override
    public List<EventRow> eventsAfter(long afterId, int limit) {
        List<EventRow> out = new ArrayList<>();
        for (EventRow e : events) {
            if (e.id > afterId && out.size() < limit) {
                out.add(e);
            }
        }
        return out;
    }

    @Override
    public List<OfferingRow> offerings() {
        return offerings;
    }
}
