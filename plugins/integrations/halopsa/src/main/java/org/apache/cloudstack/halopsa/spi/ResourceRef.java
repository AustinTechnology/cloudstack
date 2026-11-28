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
package org.apache.cloudstack.halopsa.spi;

/** A CloudStack object: a type string such as {@code VirtualMachine}, its uuid and the owning domain/account (and project, if any). */
public class ResourceRef {
    private final String type;
    private final String uuid;
    private final long domainId;
    private final long accountId;
    private final String projectUuid;

    public ResourceRef(String type, String uuid, long domainId, long accountId) {
        this(type, uuid, domainId, accountId, null);
    }

    public ResourceRef(String type, String uuid, long domainId, long accountId, String projectUuid) {
        this.type = type;
        this.uuid = uuid;
        this.domainId = domainId;
        this.accountId = accountId;
        this.projectUuid = projectUuid;
    }

    public String getType() {
        return type;
    }

    public String getUuid() {
        return uuid;
    }

    public long getDomainId() {
        return domainId;
    }

    public long getAccountId() {
        return accountId;
    }

    public String getProjectUuid() {
        return projectUuid;
    }

    @Override
    public String toString() {
        return type + ":" + uuid;
    }
}
