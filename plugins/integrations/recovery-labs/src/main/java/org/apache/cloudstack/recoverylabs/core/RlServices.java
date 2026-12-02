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
package org.apache.cloudstack.recoverylabs.core;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.recoverylabs.spi.EvidenceCollector;
import org.apache.cloudstack.recoverylabs.spi.EvidenceStore;
import org.apache.cloudstack.recoverylabs.spi.LabNetwork;
import org.apache.cloudstack.recoverylabs.spi.OrphanScanner;
import org.apache.cloudstack.recoverylabs.spi.ResourceReaper;
import org.apache.cloudstack.recoverylabs.spi.RestoreDriver;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckResult;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VerifierRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.apache.cloudstack.recoverylabs.spi.RunListener;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.Verifier;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Resolves the lane implementations of the extension interfaces (DESIGN 4.4). A lane declares its beans in its own
 * {@code spring-recoverylabs-<lane>-context.xml}; whatever is registered is found here, and what is missing falls back to a stand-in that fails with
 * {@link NotInstalledException}, so core builds and runs alone. Tests build one with the {@code with*} methods.
 */
public class RlServices {
    @Autowired(required = false)
    private List<RestoreDriver> drivers = new ArrayList<>();
    @Autowired(required = false)
    private List<LabNetwork> networks = new ArrayList<>();
    @Autowired(required = false)
    private List<Verifier> verifiers = new ArrayList<>();
    @Autowired(required = false)
    private List<EvidenceCollector> collectors = new ArrayList<>();
    @Autowired(required = false)
    private List<EvidenceStore> stores = new ArrayList<>();
    @Autowired(required = false)
    private List<TargetCatalog> catalogs = new ArrayList<>();
    @Autowired(required = false)
    private List<RunListener> listeners = new ArrayList<>();
    @Autowired(required = false)
    private List<ResourceReaper> reapers = new ArrayList<>();
    @Autowired(required = false)
    private List<OrphanScanner> scanners = new ArrayList<>();

    public RlServices withDrivers(List<RestoreDriver> v) {
        this.drivers = v;
        return this;
    }

    public RlServices withNetwork(LabNetwork v) {
        this.networks = Collections.singletonList(v);
        return this;
    }

    public RlServices withVerifier(Verifier v) {
        this.verifiers = Collections.singletonList(v);
        return this;
    }

    public RlServices withCollector(EvidenceCollector v) {
        this.collectors = Collections.singletonList(v);
        return this;
    }

    public RlServices withStore(EvidenceStore v) {
        this.stores = Collections.singletonList(v);
        return this;
    }

    public RlServices withCatalog(TargetCatalog v) {
        this.catalogs = Collections.singletonList(v);
        return this;
    }

    public RlServices withListeners(List<RunListener> v) {
        this.listeners = v;
        return this;
    }

    public RlServices withReapers(List<ResourceReaper> v) {
        this.reapers = v;
        return this;
    }

    public RlServices withScanners(List<OrphanScanner> v) {
        this.scanners = v;
        return this;
    }

    /** The first registered driver that supports the combination, or null. */
    public RestoreDriver driverFor(SourceKind s, TargetKind t, BackupPlatform p) {
        for (RestoreDriver d : drivers) {
            if (d.supports(s, t, p)) {
                return d;
            }
        }
        return null;
    }

    public List<RestoreDriver> drivers() {
        return drivers;
    }

    public LabNetwork network() {
        return networks.isEmpty() ? NOT_INSTALLED_NETWORK : networks.get(0);
    }

    public Verifier verifier() {
        return verifiers.isEmpty() ? NOT_INSTALLED_VERIFIER : verifiers.get(0);
    }

    public EvidenceCollector collector() {
        return collectors.isEmpty() ? NOT_INSTALLED_COLLECTOR : collectors.get(0);
    }

    public EvidenceStore store() {
        return stores.isEmpty() ? NOT_INSTALLED_STORE : stores.get(0);
    }

    public TargetCatalog catalog() {
        return catalogs.isEmpty() ? NOT_INSTALLED_CATALOG : catalogs.get(0);
    }

    public List<RunListener> listeners() {
        return listeners;
    }

    public List<OrphanScanner> scanners() {
        return scanners;
    }

    public ResourceReaper reaperFor(ResourceKind kind) {
        for (ResourceReaper r : reapers) {
            if (r.handles(kind)) {
                return r;
            }
        }
        return null;
    }

    private static final LabNetwork NOT_INSTALLED_NETWORK = new LabNetwork() {
        @Override
        public VlanLease lease(RunRef run) {
            throw new NotInstalledException("sandbox");
        }

        @Override
        public void attach(LabVmRef vm, VlanLease lease) {
            throw new NotInstalledException("sandbox");
        }

        @Override
        public void verifyIsolated(LabVmRef vm, VlanLease lease) {
            throw new NotInstalledException("sandbox");
        }

        @Override
        public void release(VlanLease lease) {
            // nothing was leased
        }

        @Override
        public void quarantine(VlanLease lease, String reason) {
            // nothing was leased
        }
    };

    private static final Verifier NOT_INSTALLED_VERIFIER = new Verifier() {
        @Override
        public VerifierRef create(RunRef run, VlanLease lease) {
            throw new NotInstalledException("sandbox");
        }

        @Override
        public CheckResult run(VerifierRef verifier, CheckSpec check) {
            throw new NotInstalledException("sandbox");
        }

        @Override
        public void destroy(VerifierRef verifier) {
            // nothing was created
        }
    };

    private static final EvidenceCollector NOT_INSTALLED_COLLECTOR = new EvidenceCollector() {
        @Override
        public Artefact screenshot(LabVmRef vm) {
            throw new NotInstalledException("evidence");
        }

        @Override
        public List<Artefact> extract(LabVmRef vm, List<FileSpec> files) {
            throw new NotInstalledException("evidence");
        }
    };

    private static final EvidenceStore NOT_INSTALLED_STORE = new EvidenceStore() {
        @Override
        public StoredRef put(RunRef run, String vmName, Artefact artefact) {
            throw new NotInstalledException("evidence");
        }

        @Override
        public StoredRef putReport(long domainId, String name, Artefact artefact) {
            throw new NotInstalledException("evidence");
        }

        @Override
        public URI downloadUrl(StoredRef ref, Duration ttl) {
            throw new NotInstalledException("evidence");
        }

        @Override
        public void purge(StoredRef ref) {
            // nothing was stored
        }
    };

    private static final TargetCatalog NOT_INSTALLED_CATALOG = new TargetCatalog() {
        @Override
        public TargetRef find(long id) {
            return null;
        }

        @Override
        public List<TargetRef> list() {
            return Collections.emptyList();
        }

        @Override
        public TargetCapacity capacity(TargetRef target) {
            return null;
        }
    };
}
