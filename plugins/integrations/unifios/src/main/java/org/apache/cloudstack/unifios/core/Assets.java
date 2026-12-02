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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.cloud.utils.exception.CloudRuntimeException;

/** The cluster-assets lane's files, read from fixed classpath paths (DESIGN 10.2). The lane may change the contents, never the paths. */
public final class Assets {
    public static final String BASE = "/org/apache/cloudstack/unifios/assets/";
    public static final String BOOTSTRAP_RBAC = BASE + "bootstrap-rbac.json";
    public static final String SUPERVISOR_JS = BASE + "uos-supervisor.js";

    private Assets() {
    }

    public static String read(String path) {
        try (InputStream in = Assets.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new CloudRuntimeException("Missing UniFi OS asset " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CloudRuntimeException("Cannot read UniFi OS asset " + path, e);
        }
    }
}
