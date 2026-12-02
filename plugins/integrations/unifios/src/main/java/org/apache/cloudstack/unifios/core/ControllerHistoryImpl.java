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

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.unifios.core.Db.Row;

/** JDBC implementation of {@link ControllerHistory}. */
public class ControllerHistoryImpl implements ControllerHistory {

    @Override
    public List<ControllerRow> controllers() {
        List<ControllerRow> out = new ArrayList<>();
        for (Row r : Db.query(Sql.CTL_LIST_EVERYTHING)) {
            out.add(ControllerRow.from(r));
        }
        return out;
    }

    @Override
    public List<EventRow> eventsAfter(long afterId, int limit) {
        List<EventRow> out = new ArrayList<>();
        for (Row r : Db.query(Sql.EVENT_AFTER, afterId, limit)) {
            out.add(new EventRow(r.lng("id", 0), r.lng("controller_id", 0), r.instant("created"), r.str("type"), r.str("description")));
        }
        return out;
    }

    @Override
    public List<OfferingRow> offerings() {
        List<OfferingRow> out = new ArrayList<>();
        for (Row r : Db.query(Sql.OFFERING_LIST)) {
            out.add(OfferingRow.from(r));
        }
        return out;
    }
}
