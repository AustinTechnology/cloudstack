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

import java.io.IOException;

/**
 * One bounded JSON exchange with a lab worker over SSH. The request is JSON on stdin and the reply JSON on stdout; the worker's forced command
 * ignores the command line, so nothing the caller sends can choose what runs (DESIGN 7.1). Secrets such as the VNC ticket travel only inside the
 * request.
 */
public interface WorkerTransport {
    /** What a worker answered: {@code ok}, the {@code result} object and, when not ok, the worker's fixed error {@code code} and {@code message}. */
    class Reply {
        public boolean ok;
        public java.util.Map<String, Object> result = new java.util.HashMap<>();
        public String errorCode;
        public String errorMessage;
    }

    /**
     * @param hostKey the pinned host key {@code <algorithm> <base64>}; the connection is refused when the server presents any other
     * @param privateKeyPem the plugin-generated private key (decrypted by the caller, not kept)
     */
    Reply call(String host, int port, String user, String privateKeyPem, String hostKey, java.util.Map<String, Object> request, long timeoutMillis)
            throws IOException;

    /** Connects without verifying and returns the host key the server presents, so an admin can compare it and pin it. */
    String fetchHostKey(String host, int port) throws IOException;
}
