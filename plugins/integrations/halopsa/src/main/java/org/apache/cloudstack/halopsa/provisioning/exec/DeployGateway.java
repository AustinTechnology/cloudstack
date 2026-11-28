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
package org.apache.cloudstack.halopsa.provisioning.exec;

import java.util.List;
import java.util.Optional;

import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;

/**
 * Everything the order engine needs from CloudStack, kept behind one interface so the state machine runs against a fake in tests and against
 * {@link CloudStackDeployGateway} (reads by SQL, creates through the management services and async jobs) in the management server.
 */
public interface DeployGateway {

    class DomainInfo {
        public long id;
        public String uuid;
        public String name;
        public String path;
    }

    class AccountInfo {
        public long id;
        public String uuid;
        public String name;
        public long domainId;
    }

    class OfferingInfo {
        public String uuid;
        public String name;
        public int cpu;
        public int ramMb;
        public boolean custom;
    }

    class VmInfo {
        public long id;
        public String uuid;
        public String name;
        /** CloudStack state: Allocated, Starting, Running, Stopped, Destroyed, Expunging, Error. */
        public String state;
        public String serviceOfferingUuid;
        public int cpu;
        public int ramMb;
        public boolean removed;

        public boolean isGone() {
            return removed || "Destroyed".equals(state) || "Expunging".equals(state) || "Error".equals(state);
        }

        /** Deployed and settled; {@code Starting} is a deploy still in flight. */
        public boolean isUp() {
            return "Running".equals(state) || "Stopped".equals(state);
        }
    }

    class NetworkInfo {
        public long id;
        public String uuid;
        public String name;
        public long accountId;
    }

    /** The account a step runs for; ids are null while the domain or account is still to be created by the plan. */
    class Owner {
        public Long domainId;
        public String domainUuid;
        public Long accountId;
        public String accountUuid;
        public String accountName;
    }

    class VmSpec {
        public String orderKey;
        public String name;
        public String zoneUuid;
        public String serviceOfferingUuid;
        public String templateUuid;
        public String diskOfferingUuid;
        public Long diskGb;
        public String networkUuid;
        public String networkName;
        public String ip;
        public Integer cpu;
        public Integer ramMb;
    }

    class NetSpec {
        public String orderKey;
        public String name;
        public String zoneUuid;
        public String networkOfferingUuid;
        public String gateway;
        public String netmask;
    }

    class Totals {
        public int instances;
        public int cpu;
        public long ramMb;
        public long storageGb;
        public int networks;
    }

    /** What a submit returned: the async job and, when CloudStack allocates the object up front (a VM or network), its uuid. */
    class Submitted {
        public Long jobId;
        public String resultUuid;
    }

    enum JobState { PENDING, SUCCEEDED, FAILED }

    class JobStatus {
        public JobState state;
        public String error;
        public String resultUuid;

        public JobStatus(JobState state, String error, String resultUuid) {
            this.state = state;
            this.error = error;
            this.resultUuid = resultUuid;
        }
    }

    // ---- lookups

    long rootDomainId();

    Optional<DomainInfo> domainByUuid(String uuid);

    Optional<DomainInfo> domainById(long id);

    Optional<DomainInfo> findDomain(String name, Long parentDomainId);

    Optional<AccountInfo> accountByUuid(String uuid);

    Optional<AccountInfo> findAccount(String name, long domainId);

    List<AccountInfo> accountsInDomain(long domainId);

    Optional<String> resolveTemplate(String nameOrUuid, Long domainId, String zoneUuid);

    Optional<String> resolveDiskOffering(String nameOrUuid);

    Optional<String> resolveNetwork(String nameOrUuid, Owner owner, String zoneUuid);

    Optional<NetworkInfo> defaultNetwork(Owner owner, String zoneUuid);

    Optional<NetworkInfo> findNetwork(String name, long accountId);

    OfferingInfo serviceOffering(String uuid);

    // ---- validation (blocking problems, empty when fine)

    List<String> validateCatalog(CatalogItem item);

    List<String> validateVm(Owner owner, VmSpec spec);

    List<String> validateNetwork(Owner owner, NetSpec spec);

    /** Resource limits of the owner (when it exists) and zone capacity against the totals of the whole order. */
    List<String> validateHeadroom(Owner owner, Totals totals, String zoneUuid);

    // ---- execution

    DomainInfo createDomain(String name, Long parentDomainId);

    AccountInfo createAccount(String name, long domainId);

    void setLimit(AccountInfo account, int resourceType, long max);

    /** The VM carrying detail {@code halo.order.key=<key>}, newest first, including removed ones. */
    Optional<VmInfo> findVmByOrderKey(String key);

    Optional<VmInfo> vmByUuid(String uuid);

    /** Creates the VM entity (unless {@code existing} is the allocated entity to continue) and submits the deploy as an async job under the owning account. */
    Submitted submitDeployVm(VmSpec spec, Owner owner, VmInfo existing);

    Submitted submitNetwork(NetSpec spec, Owner owner);

    JobStatus jobStatus(long jobId);

    /** Destroys the VM without expunging it. */
    Submitted submitDestroyVm(VmInfo vm);

    /** Removes an empty network the order created; false when CloudStack refuses (still in use). */
    boolean deleteNetwork(String networkUuid);
}
