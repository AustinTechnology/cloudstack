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

import com.google.gson.JsonObject;

/** API paths for the object kinds the plugin handles. */
public final class KubePaths {
    private KubePaths() {
    }

    public static final String NODES = "/api/v1/nodes";
    public static final String ALL_STATEFULSETS = "/apis/apps/v1/statefulsets";
    public static final String ALL_PODS = "/api/v1/pods";
    public static final String ALL_SERVICES = "/api/v1/services";
    public static final String ALL_PVCS = "/api/v1/persistentvolumeclaims";

    public static String namespace(String ns) {
        return "/api/v1/namespaces/" + ns;
    }

    public static String statefulSets(String ns) {
        return "/apis/apps/v1/namespaces/" + ns + "/statefulsets";
    }

    public static String statefulSet(String ns, String name) {
        return statefulSets(ns) + "/" + name;
    }

    public static String service(String ns, String name) {
        return "/api/v1/namespaces/" + ns + "/services/" + name;
    }

    public static String pvc(String ns, String name) {
        return "/api/v1/namespaces/" + ns + "/persistentvolumeclaims/" + name;
    }

    public static String pv(String name) {
        return "/api/v1/persistentvolumes/" + name;
    }

    public static String pod(String ns, String name) {
        return "/api/v1/namespaces/" + ns + "/pods/" + name;
    }

    /** The path of an object from its apiVersion, kind and metadata (used for the bootstrap list and the controller objects). */
    public static String of(JsonObject obj) {
        String apiVersion = obj.get("apiVersion").getAsString();
        String kind = obj.get("kind").getAsString();
        JsonObject meta = obj.getAsJsonObject("metadata");
        String name = meta.get("name").getAsString();
        String ns = meta.has("namespace") ? meta.get("namespace").getAsString() : null;
        String root = apiVersion.contains("/") ? "/apis/" + apiVersion : "/api/" + apiVersion;
        switch (kind) {
            case "Namespace":
                return root + "/namespaces/" + name;
            case "ClusterRole":
                return root + "/clusterroles/" + name;
            case "ClusterRoleBinding":
                return root + "/clusterrolebindings/" + name;
            case "ValidatingAdmissionPolicy":
                return root + "/validatingadmissionpolicies/" + name;
            case "ValidatingAdmissionPolicyBinding":
                return root + "/validatingadmissionpolicybindings/" + name;
            default:
                break;
        }
        String plural;
        switch (kind) {
            case "ServiceAccount":
                plural = "serviceaccounts";
                break;
            case "ConfigMap":
                plural = "configmaps";
                break;
            case "Secret":
                plural = "secrets";
                break;
            case "Service":
                plural = "services";
                break;
            case "Role":
                plural = "roles";
                break;
            case "RoleBinding":
                plural = "rolebindings";
                break;
            case "StatefulSet":
                plural = "statefulsets";
                break;
            case "Deployment":
                plural = "deployments";
                break;
            case "NetworkPolicy":
                plural = "networkpolicies";
                break;
            default:
                throw new IllegalArgumentException("Unsupported kind " + kind);
        }
        if (ns == null) {
            throw new IllegalArgumentException(kind + " " + name + " has no namespace");
        }
        return root + "/namespaces/" + ns + "/" + plural + "/" + name;
    }
}
