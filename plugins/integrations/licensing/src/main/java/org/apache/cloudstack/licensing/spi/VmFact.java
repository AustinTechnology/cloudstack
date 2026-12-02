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
package org.apache.cloudstack.licensing.spi;

import java.util.Collections;
import java.util.Map;

/** What the sampler read about one VM at one tick. {@code details} holds the VM details the ladders need (cpuNumber, External:adopt_manifest_json, halo.billing.spla). */
public final class VmFact {
    private final long vmId;
    private final String vmUuid;
    private final String name;
    private final long domainId;
    private final Long guestOsId;
    private final String guestOsName;
    private final String guestOsCategory;
    private final Map<String, String> details;

    public VmFact(long vmId, String vmUuid, String name, long domainId, Long guestOsId, String guestOsName, String guestOsCategory, Map<String, String> details) {
        this.vmId = vmId;
        this.vmUuid = vmUuid;
        this.name = name;
        this.domainId = domainId;
        this.guestOsId = guestOsId;
        this.guestOsName = guestOsName;
        this.guestOsCategory = guestOsCategory;
        this.details = details == null ? Collections.<String, String>emptyMap() : details;
    }

    public long vmId() {
        return vmId;
    }

    public String vmUuid() {
        return vmUuid;
    }

    public String name() {
        return name;
    }

    public long domainId() {
        return domainId;
    }

    public Long guestOsId() {
        return guestOsId;
    }

    public String guestOsName() {
        return guestOsName;
    }

    public String guestOsCategory() {
        return guestOsCategory;
    }

    public Map<String, String> details() {
        return details;
    }
}
