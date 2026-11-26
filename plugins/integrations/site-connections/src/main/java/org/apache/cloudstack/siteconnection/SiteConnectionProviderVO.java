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
package org.apache.cloudstack.siteconnection;

import java.util.Date;
import java.util.UUID;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.Temporal;
import javax.persistence.TemporalType;

import org.apache.cloudstack.api.Identity;
import org.apache.cloudstack.api.InternalIdentity;

import com.cloud.utils.db.Encrypt;
import com.cloud.utils.db.GenericDao;

/** A carrier account (for example one Aussie Broadband Carbon login). */
@Entity
@Table(name = "site_connection_provider")
public class SiteConnectionProviderVO implements Identity, InternalIdentity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private long id;

    @Column(name = "uuid")
    private String uuid;

    @Column(name = "name")
    private String name;

    @Column(name = "provider_type")
    private String providerType;

    @Column(name = "url")
    private String url;

    @Column(name = "username")
    private String username;

    @Encrypt
    @Column(name = "password")
    private String password;

    @Column(name = "enabled")
    private boolean enabled = true;

    @Column(name = "last_sync")
    @Temporal(TemporalType.TIMESTAMP)
    private Date lastSync;

    @Column(name = "last_sync_result")
    private String lastSyncResult;

    @Column(name = GenericDao.CREATED_COLUMN)
    @Temporal(TemporalType.TIMESTAMP)
    private Date created;

    @Column(name = GenericDao.REMOVED_COLUMN)
    @Temporal(TemporalType.TIMESTAMP)
    private Date removed;

    public SiteConnectionProviderVO() {
        uuid = UUID.randomUUID().toString();
        created = new Date();
    }

    public SiteConnectionProviderVO(String name, String providerType, String url, String username, String password) {
        this();
        this.name = name;
        this.providerType = providerType;
        this.url = url;
        this.username = username;
        this.password = password;
    }

    @Override
    public long getId() { return id; }
    @Override
    public String getUuid() { return uuid; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getProviderType() { return providerType; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Date getLastSync() { return lastSync; }
    public void setLastSync(Date lastSync) { this.lastSync = lastSync; }
    public String getLastSyncResult() { return lastSyncResult; }
    public void setLastSyncResult(String lastSyncResult) { this.lastSyncResult = lastSyncResult; }
    public Date getCreated() { return created; }
    public Date getRemoved() { return removed; }

    @Override
    public String toString() {
        return String.format("SiteConnectionProvider {id=%d, name='%s', type=%s}", id, name, providerType);
    }
}
