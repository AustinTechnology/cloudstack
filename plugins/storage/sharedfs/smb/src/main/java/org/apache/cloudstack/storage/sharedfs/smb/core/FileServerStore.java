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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;

/** Plain JDBC over {@code cloud.fileshare_server} (DESIGN 3.5). Every statement is covered by the integration card's EXPLAIN audit. */
public class FileServerStore {
    private static final String COLUMNS = "fs.id, fs.uuid, fs.sharedfs_id, fs.flavor, fs.hostname, fs.fqdn, fs.ip_mode, fs.static_ip, fs.netmask, fs.gateway, "
            + "fs.dns_servers, fs.allowed_cidrs, fs.realm, fs.netbios_domain, fs.ou, fs.directory_state, fs.health, fs.agent_version, fs.capacity_bytes, "
            + "fs.used_bytes, fs.last_status_json, fs.last_seen, fs.created";

    public FileServer insert(FileServer s) {
        s.uuid = UUID.randomUUID().toString();
        s.created = Instant.now();
        s.id = FileSharesDb.insert("INSERT INTO cloud.fileshare_server (uuid, sharedfs_id, flavor, hostname, fqdn, ip_mode, static_ip, netmask, gateway, dns_servers, "
                + "allowed_cidrs, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", s.uuid, s.sharedFsId, s.flavor, s.hostname, s.fqdn, s.ipMode, s.staticIp, s.netmask,
                s.gateway, s.dnsServers, s.allowedCidrs, s.created);
        return s;
    }

    public FileServer findBySharedFs(long sharedFsId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT " + COLUMNS + " FROM cloud.fileshare_server fs WHERE fs.sharedfs_id = ? AND fs.removed IS NULL", sharedFsId);
        return r == null ? null : FileServer.of(r);
    }

    public FileServer findById(long id) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT " + COLUMNS + " FROM cloud.fileshare_server fs WHERE fs.id = ? AND fs.removed IS NULL", id);
        return r == null ? null : FileServer.of(r);
    }

    /** True when a live file server of the account already uses the NetBIOS name. */
    public boolean hostnameInUse(long accountId, String hostname) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_server fs JOIN cloud.shared_filesystem sf ON sf.id = fs.sharedfs_id "
                + "WHERE fs.removed IS NULL AND sf.removed IS NULL AND sf.account_id = ? AND LOWER(fs.hostname) = LOWER(?)", accountId, hostname);
        return r != null && r.lng("n", 0) > 0;
    }

    /**
     * File servers visible to the caller. {@code domainIds} null means every domain; {@code accountId} non-null restricts to one account.
     * The page is applied in SQL; the second element of the result is not the total, see {@link #count}.
     */
    public List<FileServer> list(List<Long> domainIds, Long accountId, String keyword, Long sharedFsId, long offset, long limit) {
        List<Object> params = new ArrayList<>();
        String where = visibility(domainIds, accountId, keyword, sharedFsId, params);
        params.add(limit);
        params.add(offset);
        List<FileServer> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT " + COLUMNS + " FROM cloud.fileshare_server fs JOIN cloud.shared_filesystem sf ON sf.id = fs.sharedfs_id WHERE "
                + where + " ORDER BY fs.created DESC, fs.id DESC LIMIT ? OFFSET ?", params.toArray())) {
            out.add(FileServer.of(r));
        }
        return out;
    }

    public long count(List<Long> domainIds, Long accountId, String keyword, Long sharedFsId) {
        List<Object> params = new ArrayList<>();
        String where = visibility(domainIds, accountId, keyword, sharedFsId, params);
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_server fs JOIN cloud.shared_filesystem sf ON sf.id = fs.sharedfs_id WHERE " + where,
                params.toArray());
        return r == null ? 0 : r.lng("n", 0);
    }

    private static String visibility(List<Long> domainIds, Long accountId, String keyword, Long sharedFsId, List<Object> params) {
        StringBuilder w = new StringBuilder("fs.removed IS NULL AND sf.removed IS NULL");
        if (domainIds != null) {
            if (domainIds.isEmpty()) {
                w.append(" AND 1 = 0");
            } else {
                w.append(" AND sf.domain_id IN (");
                for (int i = 0; i < domainIds.size(); i++) {
                    w.append(i == 0 ? "?" : ",?");
                    params.add(domainIds.get(i));
                }
                w.append(")");
            }
        }
        if (accountId != null) {
            w.append(" AND sf.account_id = ?");
            params.add(accountId);
        }
        if (sharedFsId != null) {
            w.append(" AND fs.sharedfs_id = ?");
            params.add(sharedFsId);
        }
        if (StringUtils.isNotBlank(keyword)) {
            w.append(" AND (sf.name LIKE ? OR fs.hostname LIKE ?)");
            params.add("%" + keyword + "%");
            params.add("%" + keyword + "%");
        }
        return w.toString();
    }

    public void updateStatus(long id, String health, String agentVersion, Long capacityBytes, Long usedBytes, String directoryState, String statusJson) {
        FileSharesDb.update("UPDATE cloud.fileshare_server SET health = ?, agent_version = ?, capacity_bytes = ?, used_bytes = ?, directory_state = COALESCE(?, directory_state), "
                + "last_status_json = ?, last_seen = ? WHERE id = ?", health, agentVersion, capacityBytes, usedBytes, directoryState, statusJson, Instant.now(), id);
    }

    public void updateSettings(long id, String dnsServers, String allowedCidrs) {
        FileSharesDb.update("UPDATE cloud.fileshare_server SET dns_servers = COALESCE(?, dns_servers), allowed_cidrs = COALESCE(?, allowed_cidrs) WHERE id = ?",
                dnsServers, allowedCidrs, id);
    }

    /**
     * Written by the identity lane after a join, leave or test: all six columns are set exactly as given (a leave passes nulls and
     * {@code not_joined}). The values are never a credential.
     */
    public void updateDirectory(long id, String state, String realm, String netbiosDomain, String ou, String fqdn) {
        FileSharesDb.update("UPDATE cloud.fileshare_server SET directory_state = ?, realm = ?, netbios_domain = ?, ou = ?, fqdn = ? WHERE id = ?", state, realm, netbiosDomain, ou,
                fqdn, id);
    }

    public void markRemoved(long sharedFsId) {
        FileSharesDb.update("UPDATE cloud.fileshare_server SET removed = ? WHERE sharedfs_id = ? AND removed IS NULL", Instant.now(), sharedFsId);
    }
}
