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
package org.apache.cloudstack.halopsa.assets.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** What the assets lane needs to know about one CloudStack VM, read once per scan (CloudStack is authoritative). */
public class VmSnapshot {
    /** One attached disk. */
    public static class Disk {
        public String name;
        public long sizeGb;
        public String tier;

        public Disk(String name, long sizeGb, String tier) {
            this.name = name;
            this.sizeGb = sizeGb;
            this.tier = tier;
        }
    }

    public static final String TYPE = "VirtualMachine";

    public String uuid;
    public String name;
    public String displayName;
    public String instanceName;
    public String state;
    public String zone;
    public String hypervisor;
    public String cluster;
    public String os;
    public String template;
    public String serviceOffering;
    public String backupOffering;
    public String domainPath;
    public String account;
    public String projectUuid;
    public long domainId;
    public long accountId;
    public int vcpu;
    public long ramMb;
    public Instant created;
    public List<Disk> disks = new ArrayList<>();
    public List<String> nicIps = new ArrayList<>();
    public List<String> publicIps = new ArrayList<>();

    /** Destroyed (recoverable) and expunging VMs count as gone: their asset goes inactive (DESIGN 6.3). */
    public boolean isGone() {
        return "Destroyed".equals(state) || "Expunging".equals(state) || "Expunged".equals(state);
    }
}
