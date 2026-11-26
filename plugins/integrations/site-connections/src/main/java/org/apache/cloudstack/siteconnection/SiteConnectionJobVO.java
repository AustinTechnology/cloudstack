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

import com.cloud.utils.db.GenericDao;

/** A diagnostic or reset run against a connection, with the carrier's result. */
@Entity
@Table(name = "site_connection_job")
public class SiteConnectionJobVO implements Identity, InternalIdentity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private long id;

    @Column(name = "uuid")
    private String uuid;

    @Column(name = "connection_id")
    private long connectionId;

    @Column(name = "action")
    private String action;

    @Column(name = "action_name")
    private String actionName;

    @Column(name = "external_ref")
    private String externalRef;

    @Column(name = "state")
    private String state;

    @Column(name = "result")
    private String result;

    @Column(name = "output", length = 16777215)
    private String output;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "account_id")
    private Long accountId;

    @Column(name = GenericDao.CREATED_COLUMN)
    @Temporal(TemporalType.TIMESTAMP)
    private Date created;

    @Column(name = "completed")
    @Temporal(TemporalType.TIMESTAMP)
    private Date completed;

    public SiteConnectionJobVO() {
        uuid = UUID.randomUUID().toString();
        created = new Date();
    }

    public SiteConnectionJobVO(long connectionId, String action, String actionName, Long userId, Long accountId) {
        this();
        this.connectionId = connectionId;
        this.action = action;
        this.actionName = actionName;
        this.userId = userId;
        this.accountId = accountId;
        this.state = "Running";
    }

    @Override
    public long getId() { return id; }
    @Override
    public String getUuid() { return uuid; }
    public long getConnectionId() { return connectionId; }
    public String getAction() { return action; }
    public String getActionName() { return actionName; }
    public String getExternalRef() { return externalRef; }
    public void setExternalRef(String externalRef) { this.externalRef = externalRef; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getResult() { return result; }
    public void setResult(String result) { this.result = result; }
    public String getOutput() { return output; }
    public void setOutput(String output) { this.output = output; }
    public Long getUserId() { return userId; }
    public Long getAccountId() { return accountId; }
    public Date getCreated() { return created; }
    public Date getCompleted() { return completed; }
    public void setCompleted(Date completed) { this.completed = completed; }
}
