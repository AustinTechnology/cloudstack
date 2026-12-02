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
package org.apache.cloudstack.unifios.core;

import java.time.Instant;

import org.apache.cloudstack.unifios.core.Db.Row;

/** One {@code uos_cluster} row. {@code saTokenEnc} is the {@code DBEncryptionUtil} ciphertext and is never returned by an API. */
public final class ClusterRow {
    public long id;
    public String uuid;
    public String name;
    public long kubernetesClusterId;
    public String apiUrl;
    public String caPem;
    public String saTokenEnc;
    public long networkId;
    public long ingressIpId;
    public String baseDomain;
    public String registryPull;
    public String podCidr;
    public String serviceCidr;
    public String vpcCidr;
    public String nodeCidr;
    public int stunPortStart;
    public int stunPortEnd;
    public String placement;
    public String health;
    public String healthDetail;
    public boolean aclOk;
    public Instant lastReconcile;

    public static ClusterRow from(Row r) {
        ClusterRow c = new ClusterRow();
        c.id = r.lng("id", 0);
        c.uuid = r.str("uuid");
        c.name = r.str("name");
        c.kubernetesClusterId = r.lng("kubernetes_cluster_id", 0);
        c.apiUrl = r.str("api_url");
        c.caPem = r.str("ca_pem");
        c.saTokenEnc = r.str("sa_token_enc");
        c.networkId = r.lng("network_id", 0);
        c.ingressIpId = r.lng("ingress_ip_id", 0);
        c.baseDomain = r.str("base_domain");
        c.registryPull = r.str("registry_pull");
        c.podCidr = r.str("pod_cidr");
        c.serviceCidr = r.str("service_cidr");
        c.vpcCidr = r.str("vpc_cidr");
        c.nodeCidr = r.str("node_cidr");
        c.stunPortStart = r.integer("stun_port_start", 0);
        c.stunPortEnd = r.integer("stun_port_end", 0);
        c.placement = r.str("placement");
        c.health = r.str("health");
        c.healthDetail = r.str("health_detail");
        c.aclOk = r.bool("acl_ok");
        c.lastReconcile = r.instant("last_reconcile");
        return c;
    }
}
