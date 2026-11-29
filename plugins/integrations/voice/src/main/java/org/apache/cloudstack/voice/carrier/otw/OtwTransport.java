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
package org.apache.cloudstack.voice.carrier.otw;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import java.nio.charset.StandardCharsets;

/** One HTTP exchange with the portal. Cookies are the transport's job; redirects are followed and reported as {@link Response#finalPath}. */
public interface OtwTransport {

    class Request {
        public final String method;
        public final String path;
        public final List<String[]> query = new ArrayList<>();
        /** Form fields (application/x-www-form-urlencoded), or null for none. */
        public List<String[]> form;
        public final Map<String, String> headers = new LinkedHashMap<>();
        public int timeoutSeconds = 60;

        public Request(String method, String path) {
            this.method = method;
            this.path = path;
        }
    }

    class Response {
        public final int status;
        /** The path (no host, no query) the request ended on after redirects. */
        public final String finalPath;
        public final String contentType;
        public final byte[] body;

        public Response(int status, String finalPath, String contentType, byte[] body) {
            this.status = status;
            this.finalPath = finalPath;
            this.contentType = contentType == null ? "" : contentType;
            this.body = body == null ? new byte[0] : body;
        }

        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    Response execute(Request request) throws IOException;
}
