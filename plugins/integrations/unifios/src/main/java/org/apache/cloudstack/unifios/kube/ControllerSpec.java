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

/** Everything the object builders need about one controller (DESIGN 3.3). Plain data, so the builders can be tested without a database. */
public final class ControllerSpec {
    public String name;
    public String namespace;
    public String controllerUuid;
    public String uosUuid;
    public String version;
    public String registry = "localhost:30500";
    public String storageClass = "ceph-ssd";
    public int stunPort;
    public int replicas = 1;
    public int ramLimitMb;
    public int ramRequestMb;
    public int cpuLimitMilli;
    public int cpuRequestMilli;
    public int volumeGb;
    public String podCidr = "10.244.0.0/16";
    public String serviceCidr = "10.96.0.0/12";
    public String vpcCidr;
    public String nodeCidr;
    /** The sidecar script from the assets, put into the ConfigMap. */
    public String supervisorJs = "";

    public String image() {
        return registry + "/uosserver:" + version;
    }
}
