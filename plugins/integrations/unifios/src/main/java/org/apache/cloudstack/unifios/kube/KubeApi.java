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

import java.io.InputStream;
import java.util.function.Supplier;

import com.google.gson.JsonObject;

/**
 * What the plugin needs from a Kubernetes API server (DESIGN 1.1). {@link KubeRest} is the only real implementation; tests use a recording fake.
 * Paths are API paths such as {@code /api/v1/namespaces/uos-alpha}. There are no watches.
 */
public interface KubeApi {

    /** A raw reply: status, body and content type. Used by the pod-proxy calls, whose replies are not always JSON. */
    final class Reply {
        public final int status;
        public final byte[] body;
        public final String contentType;

        public Reply(int status, byte[] body, String contentType) {
            this.status = status;
            this.body = body;
            this.contentType = contentType;
        }

        public String text() {
            return new String(body, java.nio.charset.StandardCharsets.UTF_8);
        }

        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    JsonObject get(String path);

    /** A list call with an optional label selector (null for none). */
    JsonObject list(String path, String labelSelector);

    JsonObject create(String path, JsonObject body);

    /** Server-side apply with force, field manager {@code cloudstack-unifios}. */
    JsonObject apply(String path, JsonObject body);

    /** Replace; the body must carry the {@code metadata.resourceVersion} that was read. A 409 means somebody else wrote in between. */
    JsonObject put(String path, JsonObject body);

    JsonObject mergePatch(String path, JsonObject patch);

    /** Delete; a 404 is not an error. */
    void delete(String path);

    /**
     * Calls a pod through the apiserver pod proxy ({@code /api/v1/namespaces/<ns>/pods/<scheme>:<pod>:<port>/proxy/<path>}).
     *
     * @param body request body or null; {@code bodyLength} of -1 sends it chunked
     */
    Reply proxy(String namespace, String pod, String scheme, int port, String method, String path, String contentType, Supplier<InputStream> body,
            long bodyLength, int readTimeoutSeconds);
}
