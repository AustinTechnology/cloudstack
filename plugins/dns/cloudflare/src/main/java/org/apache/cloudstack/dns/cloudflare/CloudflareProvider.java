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

package org.apache.cloudstack.dns.cloudflare;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.cloudstack.dns.DnsProvider;
import org.apache.cloudstack.dns.DnsProviderType;
import org.apache.cloudstack.dns.DnsRecord;
import org.apache.cloudstack.dns.DnsServer;
import org.apache.cloudstack.dns.DnsZone;
import org.apache.cloudstack.dns.exception.DnsProviderException;

import com.cloud.utils.component.AdapterBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

public class CloudflareProvider extends AdapterBase implements DnsProvider {
    private static final String API = "https://api.cloudflare.com/client/v4";
    private static final String ACCOUNT = API + "/accounts/";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    private final URI endpoint;

    public CloudflareProvider() { this(URI.create(API)); }

    // Package-private injection for isolated HTTP contract exercises only.
    CloudflareProvider(URI endpoint) { this.endpoint = endpoint; }

    @Override
    public DnsProviderType getProviderType() { return DnsProviderType.Cloudflare; }

    @Override
    public boolean supportsCustomerScope() { return true; }

    private static String id(String value) throws DnsProviderException {
        if (value == null || !value.matches("[0-9a-f]{32}")) {
            throw new DnsProviderException("Invalid or missing Cloudflare object ID");
        }
        return value;
    }

    private static String account(DnsServer server) throws DnsProviderException {
        if (server.getUrl() == null || !server.getUrl().startsWith(ACCOUNT)
                || (server.getPort() != null && server.getPort() != 443)) {
            throw new DnsProviderException("Expected HTTPS Cloudflare account URL on port 443");
        }
        return id(server.getUrl().substring(ACCOUNT.length()));
    }

    JsonNode request(DnsServer server, String method, String path, ObjectNode body) throws DnsProviderException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint.toString() + path)).timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + server.getDnsApiKey()).header("Accept", "application/json");
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        try {
            HttpResponse<String> response = http.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new DnsProviderException("Cloudflare returned HTTP " + response.statusCode() + "; refresh before retrying");
            }
            JsonNode doc = JSON.readTree(response.body());
            if (doc == null || !doc.path("success").asBoolean(false) || !doc.hasNonNull("result")) {
                throw new DnsProviderException("Cloudflare did not confirm the operation");
            }
            return doc;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new DnsProviderException("Cloudflare call interrupted; refresh before retrying");
        } catch (IOException ex) {
            throw new DnsProviderException("Cloudflare response unavailable; refresh before retrying");
        }
    }

    private static String encode(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
    private static String bare(String name) { return name.replaceFirst("\\.$", "").toLowerCase(Locale.ROOT); }

    @Override
    public String validateAndResolveServer(DnsServer server) throws DnsProviderException {
        String account = account(server);
        Set<String> approved = new HashSet<>();
        if (server.getDetails() != null) {
            for (String key : server.getDetails().keySet()) {
                if (key.startsWith("zone.") && "true".equals(server.getDetail(key))) { approved.add(id(key.substring(5))); }
            }
        }
        if (approved.isEmpty()) { throw new DnsProviderException("Missing approved customer zone scope"); }
        // A shared operator token may see other customers. Only the configured zone IDs
        // are authorized on this private connection; never discover or expand that set here.
        for (String zoneId : approved) {
            JsonNode zone = request(server, "GET", "/zones/" + zoneId, null).path("result");
            if (!zoneId.equals(zone.path("id").asText()) || !account.equals(zone.path("account").path("id").asText())) {
                throw new DnsProviderException("Approved Cloudflare zone is inaccessible or belongs to another account");
            }
        }
        return account;
    }

    @Override
    public void validate(DnsServer server) throws DnsProviderException { validateAndResolveServer(server); }

    private String verify(DnsServer server, DnsZone zone, JsonNode obj) throws DnsProviderException {
        if (!account(server).equals(obj.path("account").path("id").asText()) || !bare(zone.getName()).equals(obj.path("name").asText())) {
            throw new DnsProviderException("Cloudflare zone/account binding does not match");
        }
        String uid = id(obj.path("id").asText());
        if (zone.getAccountId() != server.getAccountId() || zone.getDomainId() != server.getDomainId() || !"true".equals(server.getDetail("zone." + uid))) {
            throw new DnsProviderException("Zone is not assigned to this customer connection");
        }
        return uid;
    }

    @Override
    public String resolveExistingZone(DnsServer server, DnsZone zone) throws DnsProviderException {
        JsonNode doc = request(server, "GET", "/zones?account.id=" + account(server) + "&name=" + encode(bare(zone.getName())), null);
        if (!doc.path("result").isArray() || doc.get("result").size() != 1 || doc.path("result_info").path("total_count").asInt(-1) != 1) {
            throw new DnsProviderException("Expected exactly one existing zone in this account");
        }
        return verify(server, zone, doc.get("result").get(0));
    }

    @Override
    public boolean dnsZoneExists(DnsServer server, DnsZone zone) {
        try { resolveExistingZone(server, zone); return true; } catch (DnsProviderException ex) { return false; }
    }

    private String recordsPath(DnsServer server, DnsZone zone) throws DnsProviderException {
        String uid = id(zone.getExternalReference());
        if (!"true".equals(server.getDetail("zone." + uid))) { throw new DnsProviderException("Zone is outside the approved scope"); }
        String path = "/zones/" + uid;
        if (!uid.equals(verify(server, zone, request(server, "GET", path, null).get("result")))) {
            throw new DnsProviderException("Imported zone identity changed");
        }
        return path + "/dns_records";
    }

    private static String fqdn(DnsZone zone, String input) throws DnsProviderException {
        String domain = bare(zone.getName());
        String name = bare(input);
        if (name.equals("@")) { return domain; }
        if (name.equals(domain) || name.endsWith("." + domain)) { return name; }
        if (input.endsWith(".") || name.isBlank()) { throw new DnsProviderException("Record outside zone"); }
        return name + "." + domain;
    }

    private static String content(JsonNode item, DnsRecord.RecordType type) {
        if (type == DnsRecord.RecordType.MX) { return item.get("priority").asText() + " " + item.get("content").asText(); }
        if (type == DnsRecord.RecordType.SRV) {
            JsonNode data = item.get("data");
            return data.get("priority") + " " + data.get("weight") + " " + data.get("port") + " " + data.get("target").asText();
        }
        return item.get("content").asText();
    }

    @Override
    public List<DnsRecord> listRecords(DnsServer server, DnsZone zone) throws DnsProviderException {
        String path = recordsPath(server, zone);
        List<DnsRecord> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int page = 1; ; page++) {
            JsonNode doc = request(server, "GET", path + "?per_page=100&page=" + page, null);
            JsonNode rows = doc.get("result");
            JsonNode info = doc.path("result_info");
            if (!rows.isArray() || info.path("page").asInt(-1) != page || info.path("count").asInt(-1) != rows.size()) {
                throw new DnsProviderException("Incomplete Cloudflare record page");
            }
            for (JsonNode item : rows) {
                String uid = id(item.path("id").asText());
                if (!seen.add(uid)) { throw new DnsProviderException("Record listing changed; refresh"); }
                DnsRecord.RecordType type;
                try { type = DnsRecord.RecordType.valueOf(item.path("type").asText()); }
                catch (IllegalArgumentException unsupported) { continue; } // CloudStack's DNS type enum
                DnsRecord record = new DnsRecord(item.get("name").asText(), type, Collections.singletonList(content(item, type)), item.get("ttl").asInt());
                record.setExternalId(uid);
                readProxyState(record, item);
                out.add(record);
            }
            if (page >= info.path("total_pages").asInt(-1)) {
                if (info.path("total_count").asInt(-1) != seen.size()) { throw new DnsProviderException("Incomplete Cloudflare record list"); }
                return out;
            }
            if (rows.isEmpty()) { throw new DnsProviderException("Empty intermediate Cloudflare record page"); }
        }
    }

    @Override
    public boolean dnsRecordExists(DnsServer server, DnsZone zone, String name, String type) throws DnsProviderException {
        String path = recordsPath(server, zone) + "?name.exact=" + encode(fqdn(zone, name)) + "&type=" + encode(type) + "&per_page=1";
        JsonNode result = request(server, "GET", path, null).get("result");
        if (!result.isArray()) { throw new DnsProviderException("Invalid record lookup"); }
        return !result.isEmpty();
    }

    private ObjectNode payload(DnsRecord record) throws DnsProviderException {
        if (record.getContents() == null || record.getContents().size() != 1 || record.getTtl() < 1) {
            throw new DnsProviderException("Specify one Cloudflare record value and a positive TTL (1 for Auto)");
        }
        String value = record.getContents().get(0);
        ObjectNode body = JSON.createObjectNode().put("ttl", record.getTtl());
        switch (record.getType()) {
            case MX:
                String[] mx = value.split("\\s+", 2);
                body.put("priority", Integer.parseInt(mx[0])).put("content", bare(mx[1])); break;
            case SRV:
                String[] srv = value.split("\\s+", 4);
                body.putObject("data").put("priority", Integer.parseInt(srv[0])).put("weight", Integer.parseInt(srv[1]))
                        .put("port", Integer.parseInt(srv[2])).put("target", bare(srv[3])); break;
            case NS: case PTR: case CNAME: body.put("content", bare(value)); break;
            default: body.put("content", value);
        }
        return body;
    }

    private void verifyRecord(JsonNode item, String uid, String name, String type) throws DnsProviderException {
        if (!uid.equals(item.path("id").asText()) || !name.equalsIgnoreCase(item.path("name").asText()) || !type.equals(item.path("type").asText())) {
            throw new DnsProviderException("Record identity changed; refresh the zone");
        }
    }

    @Override
    public String addRecord(DnsServer server, DnsZone zone, DnsRecord record) throws DnsProviderException {
        String path = recordsPath(server, zone);
        String name = fqdn(zone, record.getName());
        ObjectNode body = payload(record).put("type", record.getType().name()).put("name", name);
        if (record.getType() == DnsRecord.RecordType.A || record.getType() == DnsRecord.RecordType.AAAA || record.getType() == DnsRecord.RecordType.CNAME) {
            body.put("proxied", false); // New records default to DNS-only; edits never touch this flag.
        }
        JsonNode result = request(server, "POST", path, body).get("result");
        String uid = id(result.path("id").asText());
        verifyRecord(result, uid, name, record.getType().name());
        readBack(server, path + "/" + uid, record, uid, name);
        return name;
    }

    private static boolean canProxy(DnsRecord.RecordType type, JsonNode item) {
        return (type == DnsRecord.RecordType.A || type == DnsRecord.RecordType.AAAA || type == DnsRecord.RecordType.CNAME)
                && item.path("proxiable").isBoolean() && item.get("proxiable").booleanValue()
                && item.path("proxied").isBoolean() && !item.path("locked").asBoolean(false);
    }

    private static void readProxyState(DnsRecord record, JsonNode item) {
        record.setProxiable(canProxy(record.getType(), item));
        record.setProxied(item.path("proxied").isBoolean() ? item.get("proxied").booleanValue() : null);
    }

    private void readBack(DnsServer server, String path, DnsRecord record, String uid, String name) throws DnsProviderException {
        JsonNode actual = request(server, "GET", path, null).get("result");
        verifyRecord(actual, uid, name, record.getType().name());
        record.setExternalId(uid);
        record.setContents(Collections.singletonList(content(actual, record.getType())));
        record.setTtl(actual.get("ttl").asInt());
        readProxyState(record, actual);
    }

    @Override
    public String updateRecord(DnsServer server, DnsZone zone, DnsRecord record) throws DnsProviderException {
        String uid = id(record.getExternalId());
        String path = recordsPath(server, zone) + "/" + uid;
        String name = fqdn(zone, record.getName());
        String type = record.getType().name();
        JsonNode current = request(server, "GET", path, null).get("result");
        verifyRecord(current, uid, name, type);
        Boolean desired = record.getRequestedProxied();
        ObjectNode body;
        if (desired != null) {
            if (!canProxy(record.getType(), current)) {
                throw new DnsProviderException("Cloudflare does not allow proxy changes for this record");
            }
            body = JSON.createObjectNode().put("proxied", desired.booleanValue());
        } else {
            body = payload(record);
        }
        verifyRecord(request(server, "PATCH", path, body).get("result"), uid, name, type);
        readBack(server, path, record, uid, name);
        if (desired != null && !desired.equals(record.getProxied())) {
            throw new DnsProviderException("Cloudflare did not confirm the requested proxy status; refresh the record");
        }
        return name;
    }

    @Override
    public String provisionZone(DnsServer s, DnsZone z) throws DnsProviderException { throw new DnsProviderException("Import an existing Cloudflare zone"); }
    @Override
    public void updateZone(DnsServer s, DnsZone z) throws DnsProviderException { throw new DnsProviderException("Zone settings are managed in Cloudflare"); }
    @Override
    public void deleteZone(DnsServer s, DnsZone z) throws DnsProviderException { throw new DnsProviderException("Use unmanage to unlink a Cloudflare zone"); }
    @Override
    public String deleteRecord(DnsServer server, DnsZone zone, DnsRecord record) throws DnsProviderException {
        String uid = id(record.getExternalId());
        String path = recordsPath(server, zone) + "/" + uid;
        String name = fqdn(zone, record.getName());
        verifyRecord(request(server, "GET", path, null).get("result"), uid, name, record.getType().name());
        if (!uid.equals(request(server, "DELETE", path, null).path("result").path("id").asText())) {
            throw new DnsProviderException("Cloudflare did not confirm deletion of the selected record; refresh before retrying");
        }
        return name;
    }
}
