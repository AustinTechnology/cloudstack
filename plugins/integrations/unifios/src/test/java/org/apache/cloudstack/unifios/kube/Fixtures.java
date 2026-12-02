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
package org.apache.cloudstack.unifios.kube;

/** Shared test data. */
final class Fixtures {
    private Fixtures() {
    }

    static ControllerSpec spec() {
        ControllerSpec s = new ControllerSpec();
        s.name = "alpha";
        s.namespace = "uos-alpha";
        s.controllerUuid = "11111111-2222-3333-4444-555555555555";
        s.uosUuid = KubeObjects.uosUuid(s.controllerUuid);
        s.version = "5.1.42";
        s.registry = "localhost:30500";
        s.stunPort = 3480;
        s.replicas = 1;
        s.ramLimitMb = 2048;
        s.ramRequestMb = 1200;
        s.cpuLimitMilli = 2000;
        s.cpuRequestMilli = 250;
        s.volumeGb = 20;
        s.podCidr = "10.244.0.0/16";
        s.serviceCidr = "10.96.0.0/12";
        s.vpcCidr = "172.31.0.0/16";
        s.nodeCidr = "172.31.1.0/24";
        s.supervisorJs = "// supervisor test script\n";
        return s;
    }
}
