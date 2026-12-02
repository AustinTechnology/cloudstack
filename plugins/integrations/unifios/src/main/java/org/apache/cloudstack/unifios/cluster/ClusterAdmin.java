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
package org.apache.cloudstack.unifios.cluster;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.apache.cloudstack.unifios.core.Assets;
import org.apache.cloudstack.unifios.core.ClusterRow;
import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.core.Sql;
import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeException;
import org.apache.cloudstack.unifios.kube.KubePaths;
import org.apache.cloudstack.unifios.kube.KubeRest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.kubernetes.cluster.KubernetesCluster;
import com.cloud.kubernetes.cluster.KubernetesClusterDetailsVO;
import com.cloud.kubernetes.cluster.KubernetesClusterVO;
import com.cloud.kubernetes.cluster.dao.KubernetesClusterDao;
import com.cloud.kubernetes.cluster.dao.KubernetesClusterDetailsDao;
import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Registers, re-bootstraps and removes a cluster (DESIGN 3.1). The CKS admin kubeconfig is read in memory once to apply the bootstrap RBAC and to
 * read the ServiceAccount token; the plugin keeps only {@code {api_url, ca_pem, token (encrypted)}} and never copies {@code kubeConfigData}.
 */
public class ClusterAdmin {
    private static final Logger LOG = LogManager.getLogger(ClusterAdmin.class);
    static final String TOKEN_SECRET = "/api/v1/namespaces/uos-system/secrets/uos-controller-token";
    static final int MAX_STUN_RANGE = 5000;

    @Inject
    private KubernetesClusterDao k8sClusters;
    @Inject
    private KubernetesClusterDetailsDao k8sDetails;

    /** What a bootstrap read out of the cluster. */
    static final class Bootstrap {
        String apiUrl;
        String caPem;
        String token;
        String podCidr;
        String serviceCidr;
        /** Where the API server's pod-proxy traffic comes from: the node network plus the control-plane tunnel addresses. */
        String proxySources;
    }

    /**
     * @return the uuid of the new registration
     */
    public String register(String name, String k8sClusterUuid, long ingressIpId, int stunStart, int stunEnd) {
        if (stunStart < 1024 || stunEnd > 65535 || stunEnd < stunStart || stunEnd - stunStart + 1 > MAX_STUN_RANGE) {
            throw new InvalidParameterValueException("The STUN range must be inside 1024-65535 and at most " + MAX_STUN_RANGE + " ports");
        }
        KubernetesClusterVO k8s = k8sClusters.findByUuid(k8sClusterUuid);
        if (k8s == null) {
            throw new InvalidParameterValueException("Kubernetes cluster not found");
        }
        if (k8s.getState() != KubernetesCluster.State.Running) {
            throw new InvalidParameterValueException("The Kubernetes cluster is " + k8s.getState() + ", not Running");
        }
        if (k8s.getDomainId() != Domain.ROOT_DOMAIN || k8s.getNetworkId() == null) {
            throw new InvalidParameterValueException("The Kubernetes cluster must be owned by ROOT and have a network");
        }
        if (Db.queryOne(Sql.CLUSTER_BY_K8S, k8s.getId()) != null) {
            throw new InvalidParameterValueException("This Kubernetes cluster is already registered");
        }
        long networkId = k8s.getNetworkId();
        Row net = Db.queryOne(Sql.CS_NETWORK, networkId);
        if (net == null) {
            throw new InvalidParameterValueException("The cluster network was not found");
        }
        Row ip = Db.queryOne(Sql.CS_IP, ingressIpId);
        if (ip == null || ip.lng("domain_id", 0) != Domain.ROOT_DOMAIN) {
            throw new InvalidParameterValueException("The ingress IP must exist and be owned by ROOT");
        }
        Long tierVpc = net.lng("vpc_id");
        if (tierVpc != null && !tierVpc.equals(ip.lng("vpc_id"))) {
            throw new InvalidParameterValueException("The ingress IP is not in the cluster's VPC");
        }
        Bootstrap b = bootstrap(k8s);
        String vpcCidr = null;
        if (tierVpc != null) {
            Row v = Db.queryOne(Sql.CS_VPC_CIDR, tierVpc);
            vpcCidr = v == null ? null : v.str("cidr");
        }
        // Prove the stored login before keeping it.
        KubeApi sa = new KubeRest(b.apiUrl, b.caPem, b.token, null, null);
        try {
            sa.get("/version");
            sa.list(KubePaths.NODES, null);
        } catch (KubeException e) {
            throw new CloudRuntimeException("The new ServiceAccount cannot use the cluster API: " + e.getMessage());
        }
        String uuid = UUID.randomUUID().toString();
        String enc = DBEncryptionUtil.encrypt(b.token);
        long id = Db.insert(Sql.CLUSTER_INSERT, uuid, name, k8s.getId(), b.apiUrl, b.caPem, enc, networkId, ingressIpId, b.podCidr, b.serviceCidr, vpcCidr,
                proxySources(net.str("cidr"), b.proxySources), stunStart, stunEnd);
        for (int p = stunStart; p <= stunEnd; p++) {
            Db.update(Sql.STUN_SEED, id, p);
        }
        // DESIGN 3.1 steps 5 and 6: the platform deployments and the tier ACL are checked now, so the cluster is usable without waiting for the first cycle.
        ClusterRow row = ClusterRow.from(Db.queryOne(Sql.CLUSTER_BY_ID, id));
        boolean aclOk = ClusterHealth.aclAllowsStun(row);
        ClusterHealth.Result h;
        try {
            h = ClusterHealth.platform(sa);
        } catch (KubeException e) {
            h = new ClusterHealth.Result("degraded", "Platform check failed: " + e.getMessage());
        }
        String health = !aclOk && "ok".equals(h.health) ? "degraded" : h.health;
        String detail = !aclOk ? "The tier ACL is missing the STUN rule" + (h.detail == null ? "" : "; " + h.detail) : h.detail;
        Db.update(Sql.CLUSTER_UPDATE_HEALTH, health, detail, aclOk ? 1 : 0, id);
        return uuid;
    }

    /** Applies the bootstrap RBAC with the admin credential and reads the ServiceAccount login. */
    Bootstrap bootstrap(KubernetesCluster k8s) {
        KubernetesClusterDetailsVO d = k8sDetails.findDetail(k8s.getId(), "kubeConfigData");
        if (d == null || d.getValue() == null) {
            throw new InvalidParameterValueException("The Kubernetes cluster has no kubeconfig yet");
        }
        KubeconfigReader cfg;
        try {
            cfg = KubeconfigReader.parse(KubeconfigReader.fromDetail(d.getValue()));
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterValueException("The cluster kubeconfig cannot be used: " + e.getMessage());
        }
        String endpoint = k8s.getEndpoint() != null && !k8s.getEndpoint().isBlank() ? k8s.getEndpoint() : cfg.server;
        if (endpoint == null) {
            throw new InvalidParameterValueException("The Kubernetes cluster has no API endpoint");
        }
        JsonObject rbac = JsonParser.parseString(Assets.read(Assets.BOOTSTRAP_RBAC)).getAsJsonObject();
        if (!rbac.has("items") || rbac.getAsJsonArray("items").size() == 0) {
            throw new CloudRuntimeException("The bootstrap RBAC asset is empty: the cluster-assets lane has not provided bootstrap-rbac.json");
        }
        KubeApi admin = new KubeRest(endpoint, cfg.caPem, null, cfg.clientCertPem, cfg.clientKeyPem);
        Bootstrap b = new Bootstrap();
        b.apiUrl = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
        b.caPem = cfg.caPem;
        try {
            for (JsonElement e : rbac.getAsJsonArray("items")) {
                JsonObject o = e.getAsJsonObject();
                admin.apply(KubePaths.of(o), o);
            }
            JsonObject secret = awaitToken(admin);
            b.token = new String(Base64.getDecoder().decode(secret.getAsJsonObject("data").get("token").getAsString()), StandardCharsets.UTF_8);
            if (secret.getAsJsonObject("data").has("ca.crt")) {
                b.caPem = new String(Base64.getDecoder().decode(secret.getAsJsonObject("data").get("ca.crt").getAsString()), StandardCharsets.UTF_8);
            }
            readCidrs(admin, b);
        } catch (KubeException e) {
            throw new CloudRuntimeException("Bootstrapping the cluster failed: " + e.getMessage());
        }
        return b;
    }

    private static JsonObject awaitToken(KubeApi admin) {
        for (int i = 0; i < 30; i++) {
            JsonObject s = admin.get(TOKEN_SECRET);
            if (s.has("data") && s.getAsJsonObject("data").has("token") && !s.getAsJsonObject("data").get("token").getAsString().isEmpty()) {
                return s;
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new CloudRuntimeException("The ServiceAccount token was not issued in time");
    }

    /**
     * The pod and service subnets, and the control-plane tunnel addresses. CKS clusters carry no podSubnet in the kubeadm
     * config (Calico's pool is used), so the pod subnet falls back to the Calico IPPool and then to the CKS default.
     */
    private static void readCidrs(KubeApi admin, Bootstrap b) {
        b.podCidr = "192.168.0.0/16";
        b.serviceCidr = "10.96.0.0/12";
        boolean podFound = false;
        try {
            JsonObject cm = admin.get("/api/v1/namespaces/kube-system/configmaps/kubeadm-config");
            String cfg = cm.getAsJsonObject("data").get("ClusterConfiguration").getAsString();
            Matcher pod = Pattern.compile("(?m)^\\s*podSubnet:\\s*(\\S+)\\s*$").matcher(cfg);
            Matcher svc = Pattern.compile("(?m)^\\s*serviceSubnet:\\s*(\\S+)\\s*$").matcher(cfg);
            if (pod.find()) {
                b.podCidr = pod.group(1);
                podFound = true;
            }
            if (svc.find()) {
                b.serviceCidr = svc.group(1);
            }
        } catch (RuntimeException e) {
            LOG.debug("Using the default service CIDR: {}", e.getMessage());
        }
        if (!podFound) {
            try {
                JsonArray pools = admin.get("/apis/crd.projectcalico.org/v1/ippools").getAsJsonArray("items");
                if (pools.size() > 0) {
                    b.podCidr = pools.get(0).getAsJsonObject().getAsJsonObject("spec").get("cidr").getAsString();
                }
            } catch (RuntimeException e) {
                LOG.debug("Using the default pod CIDR: {}", e.getMessage());
            }
        }
        // The API server reaches a pod on another node through the overlay, so the source is the control-plane node's tunnel
        // address, not its node IP (Calico IPIP/VXLAN).
        StringBuilder src = new StringBuilder();
        try {
            for (JsonElement e : admin.list(KubePaths.NODES, "node-role.kubernetes.io/control-plane").getAsJsonArray("items")) {
                JsonObject ann = e.getAsJsonObject().getAsJsonObject("metadata").getAsJsonObject("annotations");
                for (String key : new String[] {"projectcalico.org/IPv4IPIPTunnelAddr", "projectcalico.org/IPv4VXLANTunnelAddr"}) {
                    if (ann != null && ann.has(key) && !ann.get(key).getAsString().isEmpty()) {
                        src.append(src.length() == 0 ? "" : ",").append(ann.get(key).getAsString()).append("/32");
                    }
                }
            }
        } catch (RuntimeException e) {
            LOG.debug("No control-plane tunnel addresses: {}", e.getMessage());
        }
        b.proxySources = src.toString();
    }

    /** The node network plus the tunnel addresses, as stored in {@code node_cidr} (varchar(64): addresses that do not fit are dropped). */
    static String proxySources(String nodeCidr, String tunnels) {
        StringBuilder out = new StringBuilder(nodeCidr == null ? "" : nodeCidr);
        if (tunnels != null && !tunnels.isEmpty()) {
            for (String t : tunnels.split(",")) {
                if (out.length() + t.length() + 1 <= 64) {
                    out.append(out.length() == 0 ? "" : ",").append(t);
                }
            }
        }
        return out.toString();
    }

    /** Rotates the ServiceAccount token from the current CKS kubeconfig ({@code updateUniFiOSCluster rebootstrap=true}). */
    public void rebootstrap(ClusterRow c) {
        KubernetesClusterVO k8s = k8sClusters.findById(c.kubernetesClusterId);
        if (k8s == null) {
            throw new InvalidParameterValueException("The Kubernetes cluster no longer exists");
        }
        KubeconfigReader cfg;
        KubernetesClusterDetailsVO d = k8sDetails.findDetail(k8s.getId(), "kubeConfigData");
        if (d == null) {
            throw new InvalidParameterValueException("The Kubernetes cluster has no kubeconfig");
        }
        cfg = KubeconfigReader.parse(KubeconfigReader.fromDetail(d.getValue()));
        try {
            KubeApi admin = new KubeRest(c.apiUrl, c.caPem, null, cfg.clientCertPem, cfg.clientKeyPem);
            admin.delete(TOKEN_SECRET);
        } catch (KubeException e) {
            throw new CloudRuntimeException("Cannot reach the cluster with the CKS login: " + e.getMessage());
        }
        Bootstrap b = bootstrap(k8s);
        Db.update(Sql.CLUSTER_UPDATE_TOKEN, b.apiUrl, b.caPem, DBEncryptionUtil.encrypt(b.token), c.id);
        Row net = Db.queryOne(Sql.CS_NETWORK, c.networkId);
        if (net != null) {
            Db.update(Sql.CLUSTER_UPDATE_CIDRS, b.podCidr, proxySources(net.str("cidr"), b.proxySources), c.id);
        }
    }

    /** Removes the plugin's ServiceAccount and RBAC from the cluster, best effort (the CKS cluster may be gone). */
    public void removeBootstrap(ClusterRow c) {
        try {
            KubernetesClusterVO k8s = k8sClusters.findById(c.kubernetesClusterId);
            KubernetesClusterDetailsVO d = k8s == null ? null : k8sDetails.findDetail(k8s.getId(), "kubeConfigData");
            if (d == null) {
                return;
            }
            KubeconfigReader cfg = KubeconfigReader.parse(KubeconfigReader.fromDetail(d.getValue()));
            KubeApi admin = new KubeRest(c.apiUrl, c.caPem, null, cfg.clientCertPem, cfg.clientKeyPem);
            JsonObject rbac = JsonParser.parseString(Assets.read(Assets.BOOTSTRAP_RBAC)).getAsJsonObject();
            if (rbac.has("items")) {
                for (JsonElement e : rbac.getAsJsonArray("items")) {
                    JsonObject o = e.getAsJsonObject();
                    if (!"Namespace".equals(o.get("kind").getAsString())) {
                        admin.delete(KubePaths.of(o));
                    }
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not remove the UniFi OS ServiceAccount from cluster {}: {}", c.name, e.getMessage());
        }
    }
}
