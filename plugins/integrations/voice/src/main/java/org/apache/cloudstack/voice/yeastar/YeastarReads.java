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
package org.apache.cloudstack.voice.yeastar;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/** The read calls the PBX and phones lanes poll (DESIGN 3.4). An empty list comes back from the PBX as {@code data: null}, not {@code []}. */
public class YeastarReads {
    public static final int PAGE_SIZE = 100;

    public static class SystemInfo {
        public String deviceName;
        public String model;
        public String serial;
        public String firmware;
    }

    public static class Capacity {
        public int extensionCapacity;
        public int extensionUsed;
        public int concurrentCapacity;
        public int concurrentUsed;
    }

    public static class Extension {
        public long id;
        public String number;
        public String name;
        /** Registered on any client type; see {@link #isOnline(JsonNode)}. */
        public boolean online;
        public String sipPhoneIp;
    }

    public static class Trunk {
        public long id;
        public String name;
        public String type;
        public int status;
        public String hostPort;
        public String username;
    }

    public static class Phone {
        public long id;
        public String mac;
        public String vendor;
        public String model;
        public String firmware;
        public String templateName;
        public String assignedExtStatus;
        public String assignedExtNumber;
        public String assignedExtName;
        public String ip;
    }

    private final YeastarSession session;

    public YeastarReads(YeastarSession session) {
        this.session = session;
    }

    public SystemInfo systemInformation() {
        JsonNode d = session.get("system/information", null).path("data");
        SystemInfo s = new SystemInfo();
        s.deviceName = d.path("device_name").asText(null);
        s.model = d.path("model_name").asText(null);
        s.serial = d.path("sn").asText(null);
        s.firmware = d.path("firmware_version").asText(null);
        return s;
    }

    public Capacity systemCapacity() {
        JsonNode d = session.get("system/capacity", null).path("data");
        Capacity c = new Capacity();
        c.extensionCapacity = d.path("extension_capacity").asInt();
        c.extensionUsed = d.path("extension_used").asInt();
        c.concurrentCapacity = d.path("cc_capacity").asInt();
        c.concurrentUsed = d.path("cc_used").asInt();
        return c;
    }

    private interface Mapper<T> {
        T map(JsonNode row);
    }

    private <T> List<T> pages(String endpoint, Mapper<T> mapper) {
        List<T> out = new ArrayList<>();
        int page = 1;
        while (true) {
            JsonNode n = session.get(endpoint, session.page(page, PAGE_SIZE));
            JsonNode data = n.path("data");
            if (!data.isArray() || data.size() == 0) {
                break;
            }
            for (JsonNode row : data) {
                out.add(mapper.map(row));
            }
            int total = n.path("total_number").asInt(out.size());
            if (out.size() >= total || data.size() < PAGE_SIZE) {
                break;
            }
            page++;
        }
        return out;
    }

    public List<Extension> extensions() {
        return pages("extension/list", r -> {
            Extension e = new Extension();
            e.id = r.path("id").asLong();
            e.number = r.path("number").asText(null);
            e.name = r.path("caller_id_name").asText(null);
            JsonNode sip = r.path("online_status").path("sip_phone");
            e.online = isOnline(r.path("online_status"));
            JsonNode list = sip.path("status_list");
            e.sipPhoneIp = list.isArray() && list.size() > 0 ? list.get(0).path("ip").asText(null) : null;
            return e;
        });
    }

    /** The client types an extension can register from, as keys of {@code online_status}. */
    static final String[] CLIENT_TYPES = {"sip_phone", "linkus_desktop", "linkus_mobile", "linkus_web", "fxs_phone"};

    /**
     * An extension is online when any client type has a registered contact. A client's top-level {@code status} is not
     * reliable: on 83.20/83.25 a registered SIP phone reports {@code sip_phone.status = 0} with
     * {@code status_list = [{status: 1}]}, while Linkus sets both. So read {@code status_list[].status} and fall back to the
     * top-level {@code status} only when the client has no {@code status_list} (older shape).
     */
    static boolean isOnline(JsonNode onlineStatus) {
        for (String type : CLIENT_TYPES) {
            JsonNode client = onlineStatus.path(type);
            JsonNode list = client.path("status_list");
            if (list.isArray()) {
                for (JsonNode contact : list) {
                    if (contact.path("status").asInt() == 1) {
                        return true;
                    }
                }
            } else if (client.path("status").asInt() == 1) {
                return true;
            }
        }
        return false;
    }

    public List<Trunk> trunks() {
        return pages("trunk/list", r -> {
            Trunk t = new Trunk();
            t.id = r.path("id").asLong();
            t.name = r.path("name").asText(null);
            t.type = r.path("type").asText(null);
            t.status = r.path("status").asInt();
            t.hostPort = r.path("host_port").asText(null);
            t.username = r.path("username").asText(null);
            return t;
        });
    }

    public List<Phone> phones() {
        return pages("phone/search", r -> {
            Phone p = new Phone();
            p.id = r.path("id").asLong();
            p.mac = r.path("mac").asText(null);
            p.vendor = r.path("vendor").asText(null);
            p.model = r.path("model").asText(null);
            p.firmware = r.path("firmware").asText(null);
            p.templateName = r.path("template_name").asText(null);
            p.assignedExtStatus = r.path("assigned_ext_status").asText(null);
            p.assignedExtNumber = r.path("assigned_ext_num").asText(null);
            p.assignedExtName = r.path("assigned_ext_name").asText(null);
            p.ip = r.path("ip").asText(null);
            return p;
        });
    }
}
