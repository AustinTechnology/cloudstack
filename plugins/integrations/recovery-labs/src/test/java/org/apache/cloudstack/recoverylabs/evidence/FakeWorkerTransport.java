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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** A scripted worker: one handler per op, every request recorded. No SSH, no secrets. */
public class FakeWorkerTransport implements WorkerTransport {
    public static final String PYZ = "ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12";
    final List<Map<String, Object>> requests = new ArrayList<>();
    final List<String> hosts = new ArrayList<>();
    final Map<String, Function<Map<String, Object>, Map<String, Object>>> handlers = new HashMap<>();
    String presentedHostKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFAKEHOSTKEYFAKEHOSTKEYFAKEHOSTKEYFAKEHOSTKEY";
    boolean unreachable;
    boolean refuse;

    @Override
    public Reply call(String host, int port, String user, String privateKeyPem, String hostKey, Map<String, Object> request, long timeoutMillis) throws IOException {
        if (unreachable) {
            throw new IOException("connection refused");
        }
        if (!hostKey.equals(presentedHostKey)) {
            throw new IOException("host key does not match the pin");
        }
        requests.add(request);
        hosts.add(host);
        Reply r = new Reply();
        if (refuse) {
            r.ok = false;
            r.errorCode = "refused";
            r.errorMessage = "not allowed";
            return r;
        }
        Function<Map<String, Object>, Map<String, Object>> h = handlers.get(String.valueOf(request.get("op")));
        r.ok = true;
        r.result = h == null ? new HashMap<>() : h.apply(request);
        r.result.putIfAbsent("pyz_sha256", PYZ);
        return r;
    }

    @Override
    public String fetchHostKey(String host, int port) throws IOException {
        if (unreachable) {
            throw new IOException("connection refused");
        }
        return presentedHostKey;
    }

    static Map<String, Object> tools(boolean all) {
        Map<String, Object> t = new HashMap<>();
        for (String n : new String[] {"qemu-nbd", "rbd", "mount", "blkid"}) {
            t.put(n, all);
        }
        Map<String, Object> caps = new HashMap<>();
        caps.put("tools", t);
        caps.put("version", "1");
        return caps;
    }
}
