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
package org.apache.cloudstack.unifios.reconcile;

import org.apache.cloudstack.unifios.core.ClusterRow;
import org.apache.cloudstack.unifios.core.ControllerRow;
import org.apache.cloudstack.unifios.core.OfferingRow;
import org.apache.cloudstack.unifios.kube.ControllerSpec;

/** Builds the {@link ControllerSpec} of a controller from its rows. */
public final class Specs {
    private Specs() {
    }

    /** @param supervisorJs the sidecar script from the assets */
    public static ControllerSpec of(ControllerRow c, OfferingRow o, ClusterRow cl, String supervisorJs) {
        ControllerSpec s = new ControllerSpec();
        s.name = c.name;
        s.namespace = c.namespace;
        s.controllerUuid = c.uuid;
        s.uosUuid = c.uosUuid;
        s.version = c.versionRequested;
        s.registry = cl.registryPull;
        s.stunPort = c.stunPort;
        s.replicas = wantsPod(c.state) ? 1 : 0;
        s.ramLimitMb = o.ramLimitMb;
        s.ramRequestMb = o.ramRequestMb;
        s.cpuLimitMilli = o.cpuLimitMilli;
        s.cpuRequestMilli = o.cpuRequestMilli;
        s.volumeGb = o.volumeGb;
        s.podCidr = cl.podCidr;
        s.serviceCidr = cl.serviceCidr;
        s.vpcCidr = cl.vpcCidr;
        s.nodeCidr = cl.nodeCidr;
        s.supervisorJs = supervisorJs;
        return s;
    }

    /** A pod runs while the controller is being created or is active; it is stopped while deleting or retained. */
    public static boolean wantsPod(String state) {
        return "creating".equals(state) || "active".equals(state) || "error".equals(state);
    }
}
