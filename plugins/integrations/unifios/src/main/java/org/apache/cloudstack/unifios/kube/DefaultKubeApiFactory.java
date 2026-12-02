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

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

import org.apache.cloudstack.unifios.core.ClusterRow;

import com.cloud.utils.crypt.DBEncryptionUtil;

/** Decrypts the stored token and caches one client per cluster until its token or endpoint changes. */
public class DefaultKubeApiFactory implements KubeApiFactory {
    private final Map<Long, Cached> cache = new ConcurrentHashMap<>();

    private static final class Cached {
        final String key;
        final KubeApi api;

        Cached(String key, KubeApi api) {
            this.key = key;
            this.api = api;
        }
    }

    @Override
    public KubeApi open(ClusterRow c) {
        if (c.saTokenEnc == null) {
            throw new KubeException(0, "Cluster " + c.name + " has no stored ServiceAccount token");
        }
        String key = c.apiUrl + "|" + c.saTokenEnc.hashCode() + "|" + c.caPem.hashCode();
        Cached cur = cache.get(c.id);
        if (cur != null && cur.key.equals(key)) {
            return cur.api;
        }
        String token = DBEncryptionUtil.decrypt(c.saTokenEnc);
        KubeApi api = new KubeRest(c.apiUrl, c.caPem, token, null, null);
        cache.put(c.id, new Cached(key, api));
        return api;
    }
}
