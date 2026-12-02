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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class KubePathsTest {

    private static JsonObject obj(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    public void controllerObjectsMapToTheirApiPaths() {
        ControllerSpec s = Fixtures.spec();
        assertEquals("/api/v1/namespaces/uos-alpha", KubePaths.of(KubeObjects.namespace(s)));
        assertEquals("/api/v1/namespaces/uos-alpha/serviceaccounts/uos", KubePaths.of(KubeObjects.serviceAccount(s)));
        assertEquals("/apis/rbac.authorization.k8s.io/v1/namespaces/uos-alpha/roles/uos-self", KubePaths.of(KubeObjects.role(s)));
        assertEquals("/apis/rbac.authorization.k8s.io/v1/namespaces/uos-alpha/rolebindings/uos-self", KubePaths.of(KubeObjects.roleBinding(s)));
        assertEquals("/api/v1/namespaces/uos-alpha/configmaps/uos-supervisor", KubePaths.of(KubeObjects.supervisorConfigMap(s)));
        assertEquals("/apis/networking.k8s.io/v1/namespaces/uos-alpha/networkpolicies/uos", KubePaths.of(KubeObjects.networkPolicy(s)));
        assertEquals("/api/v1/namespaces/uos-alpha/services/uos-stun", KubePaths.of(KubeObjects.stunService(s)));
        assertEquals("/api/v1/namespaces/uos-alpha/services/uos", KubePaths.of(KubeObjects.publishService(s)));
        assertEquals("/apis/apps/v1/namespaces/uos-alpha/statefulsets/uos", KubePaths.of(KubeObjects.statefulSet(s, null)));
    }

    @Test
    public void bootstrapKindsAreClusterScopedOrNamespaced() {
        assertEquals("/apis/rbac.authorization.k8s.io/v1/clusterroles/uos-controller",
                KubePaths.of(obj("{\"apiVersion\":\"rbac.authorization.k8s.io/v1\",\"kind\":\"ClusterRole\",\"metadata\":{\"name\":\"uos-controller\"}}")));
        assertEquals("/apis/admissionregistration.k8s.io/v1/validatingadmissionpolicies/uos-controller-scope",
                KubePaths.of(obj("{\"apiVersion\":\"admissionregistration.k8s.io/v1\",\"kind\":\"ValidatingAdmissionPolicy\",\"metadata\":{\"name\":\"uos-controller-scope\"}}")));
        assertEquals("/api/v1/namespaces/uos-system/secrets/uos-controller-token",
                KubePaths.of(obj("{\"apiVersion\":\"v1\",\"kind\":\"Secret\",\"metadata\":{\"name\":\"uos-controller-token\",\"namespace\":\"uos-system\"}}")));
    }

    @Test
    public void anUnknownKindOrAMissingNamespaceIsRefused() {
        try {
            KubePaths.of(obj("{\"apiVersion\":\"v1\",\"kind\":\"Pod\",\"metadata\":{\"name\":\"x\",\"namespace\":\"n\"}}"));
            fail();
        } catch (IllegalArgumentException expected) {
            // fine
        }
        try {
            KubePaths.of(obj("{\"apiVersion\":\"v1\",\"kind\":\"ConfigMap\",\"metadata\":{\"name\":\"x\"}}"));
            fail();
        } catch (IllegalArgumentException expected) {
            // fine
        }
    }
}
