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
package org.apache.cloudstack.voice.carrier.otw;

import java.util.ArrayList;
import java.util.List;

/** DataTables server-side parameters. Some OTW endpoints answer 500 unless the real {@code columns[i][data]} names are sent. */
public final class OtwDataTables {
    /** The trunk list columns from the contract. */
    public static final String[] TRUNK_COLUMNS = {"0", "alias", "sip_user_name", "sip_user_subnet", "sip_user_cid_number", "channel_limit"};
    /** The port list columns. */
    public static final String[] PORT_COLUMNS = {"id", "customer_name", "description", "current_status", "port_type", "last_updated", "portdate", "x"};

    private OtwDataTables() {
    }

    public static List<String[]> params(String[] columns, int orderColumn, int start, int length) {
        return params(columns, orderColumn, start, length, "");
    }

    public static List<String[]> params(String[] columns, int orderColumn, int start, int length, String search) {
        List<String[]> q = new ArrayList<>();
        q.add(new String[] {"draw", "1"});
        for (int i = 0; i < columns.length; i++) {
            q.add(new String[] {"columns[" + i + "][data]", columns[i]});
            q.add(new String[] {"columns[" + i + "][name]", ""});
            q.add(new String[] {"columns[" + i + "][searchable]", "true"});
            q.add(new String[] {"columns[" + i + "][orderable]", "true"});
            q.add(new String[] {"columns[" + i + "][search][value]", ""});
            q.add(new String[] {"columns[" + i + "][search][regex]", "false"});
        }
        q.add(new String[] {"order[0][column]", String.valueOf(orderColumn)});
        q.add(new String[] {"order[0][dir]", "asc"});
        q.add(new String[] {"start", String.valueOf(start)});
        q.add(new String[] {"length", String.valueOf(length)});
        q.add(new String[] {"search[value]", search == null ? "" : search});
        q.add(new String[] {"search[regex]", "false"});
        return q;
    }

    /** The simple list parameters used by the {@code json_list} endpoints that need no column names. */
    public static List<String[]> simple(int start, int length, String search) {
        List<String[]> q = new ArrayList<>();
        q.add(new String[] {"draw", "1"});
        q.add(new String[] {"start", String.valueOf(start)});
        q.add(new String[] {"length", String.valueOf(length)});
        q.add(new String[] {"search[value]", search == null ? "" : search});
        q.add(new String[] {"search[regex]", "false"});
        return q;
    }
}
