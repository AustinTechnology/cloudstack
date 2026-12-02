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
package org.apache.cloudstack.recoverylabs.evidence;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.cloud.utils.exception.CloudRuntimeException;

/** An in-memory bucket with versioning: a delete adds nothing, deleteAllVersions removes every version. */
public class MemObjectStore implements ObjectStoreClient {
    final Map<String, List<byte[]>> objects = new HashMap<>();
    String publicEndpoint;
    String etagOverride;
    boolean unreachable;

    @Override
    public String put(String key, byte[] data, String contentType) {
        objects.computeIfAbsent(key, k -> new ArrayList<>()).add(data.clone());
        if (etagOverride != null) {
            return etagOverride;
        }
        try {
            return SigV4.hex(java.security.MessageDigest.getInstance("MD5").digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public byte[] get(String key) {
        List<byte[]> v = objects.get(key);
        return v == null || v.isEmpty() ? null : v.get(v.size() - 1).clone();
    }

    @Override
    public void deleteAllVersions(String key) {
        objects.remove(key);
    }

    @Override
    public URI presignGet(String key, Duration ttl) {
        return publicEndpoint == null ? null : URI.create(publicEndpoint + "/bucket/" + key + "?X-Amz-Expires=" + ttl.getSeconds());
    }

    @Override
    public void checkBucket() {
        if (unreachable) {
            throw new CloudRuntimeException("Evidence store: HEAD bucket failed with HTTP 503");
        }
    }

    @Override
    public boolean hasPublicEndpoint() {
        return publicEndpoint != null;
    }

    /** Flips one byte of the newest version, as bit rot or tampering would. */
    void corrupt(String key) {
        List<byte[]> v = objects.get(key);
        v.get(v.size() - 1)[0] ^= 1;
    }
}
