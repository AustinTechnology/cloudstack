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

import java.math.BigDecimal;

import org.apache.cloudstack.unifios.core.Db.Row;

/** One {@code uos_offering} row (a size). */
public final class OfferingRow {
    public long id;
    public String uuid;
    public String name;
    public String displayText;
    public String meterKey;
    public int ramLimitMb;
    public int ramRequestMb;
    public int cpuLimitMilli;
    public int cpuRequestMilli;
    public int volumeGb;
    public BigDecimal priceMonthlyEx;
    public int sortKey;
    public boolean active;

    public static OfferingRow from(Row r) {
        OfferingRow o = new OfferingRow();
        o.id = r.lng("id", 0);
        o.uuid = r.str("uuid");
        o.name = r.str("name");
        o.displayText = r.str("display_text");
        o.meterKey = r.str("meter_key");
        o.ramLimitMb = r.integer("ram_limit_mb", 0);
        o.ramRequestMb = r.integer("ram_request_mb", 0);
        o.cpuLimitMilli = r.integer("cpu_limit_milli", 0);
        o.cpuRequestMilli = r.integer("cpu_request_milli", 0);
        o.volumeGb = r.integer("volume_gb", 0);
        Object p = r.get("price_monthly_ex");
        o.priceMonthlyEx = p == null ? BigDecimal.ZERO : new BigDecimal(p.toString());
        o.sortKey = r.integer("sort_key", 0);
        o.active = r.bool("active");
        return o;
    }
}
