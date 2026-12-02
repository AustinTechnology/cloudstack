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
package org.apache.cloudstack.recoverylabs.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;

/** The shared Proxmox client against a local stand-in: token header, prefix, form-encoded writes, the data envelope and error mapping. */
public class PveRestTest {

    @Test
    public void speaksTheProxmoxTransport() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final String[] seen = new String[3];
        server.createContext("/api2/json/nodes/p3/qemu/990001/config", ex -> {
            seen[0] = ex.getRequestHeaders().getFirst("Authorization");
            seen[1] = ex.getRequestURI().getQuery();
            byte[] body = "{\"data\":{\"net0\":\"virtio=AA:BB,bridge=vmbr0,tag=1100\"}}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/api2/json/nodes/p3/qemu/990001/status/start", ex -> {
            seen[2] = ex.getRequestMethod() + " " + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = "{\"data\":\"UPID:p3:1\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/api2/json/missing", ex -> {
            ex.sendResponseHeaders(403, -1);
            ex.close();
        });
        server.start();
        try {
            PveRest pve = new PveRest("http://127.0.0.1:" + server.getAddress().getPort() + "/", "rl@pve!lab", "s3cr3t", true, 5);
            JsonNode cfg = pve.get("/nodes/p3/qemu/990001/config", Collections.singletonMap("current", "1"));
            assertEquals("virtio=AA:BB,bridge=vmbr0,tag=1100", cfg.get("net0").asText());
            assertEquals("PVEAPIToken=rl@pve!lab=s3cr3t", seen[0]);
            assertEquals("current=1", seen[1]);

            Map<String, String> form = new LinkedHashMap<>();
            form.put("skiplock", "1");
            form.put("note", "a b&c");
            assertEquals("UPID:p3:1", pve.post("nodes/p3/qemu/990001/status/start", form).asText());
            assertEquals("POST skiplock=1&note=a+b%26c", seen[2]);

            try {
                pve.get("/missing", null);
                fail();
            } catch (CloudRuntimeException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("HTTP 403"));
                assertTrue("the secret never reaches an error message", !e.getMessage().contains("s3cr3t"));
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void aServerThatIsNotThereIsAClearFailure() throws Exception {
        try {
            new PveRest("http://127.0.0.1:1", "rl@pve!lab", "x", true, 2).get("/version", null);
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("failed"));
        }
    }
}
