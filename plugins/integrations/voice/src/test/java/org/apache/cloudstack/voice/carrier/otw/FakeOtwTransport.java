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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A scripted portal: answers by "METHOD path", one queued response at a time (the last one repeats), and records every request. */
class FakeOtwTransport implements OtwTransport {
    static class Seen {
        final String method;
        final String path;
        final List<String[]> form;
        final Map<String, String> headers;

        Seen(Request r) {
            this.method = r.method;
            this.path = r.path;
            this.form = r.form == null ? null : new ArrayList<>(r.form);
            this.headers = new HashMap<>(r.headers);
        }

        String get(String name) {
            for (String[] p : form) {
                if (p[0].equals(name)) {
                    return p[1];
                }
            }
            return null;
        }

        List<String> all(String name) {
            List<String> out = new ArrayList<>();
            for (String[] p : form) {
                if (p[0].equals(name)) {
                    out.add(p[1]);
                }
            }
            return out;
        }
    }

    private final Map<String, Deque<Response>> routes = new HashMap<>();
    final List<Seen> seen = new ArrayList<>();

    static String resource(String name) {
        try (InputStream in = FakeOtwTransport.class.getResourceAsStream("/otw/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    static byte[] bytes(String name) {
        try (InputStream in = FakeOtwTransport.class.getResourceAsStream("/otw/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    FakeOtwTransport on(String method, String path, Response... responses) {
        Deque<Response> q = routes.computeIfAbsent(method + " " + path, k -> new ArrayDeque<>());
        for (Response r : responses) {
            q.addLast(r);
        }
        return this;
    }

    static Response html(String finalPath, String body) {
        return new Response(200, finalPath, "text/html", body.getBytes(StandardCharsets.UTF_8));
    }

    static Response json(String body) {
        return new Response(200, "/x", "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    /** The standard login conversation for an account the user lands on directly. */
    FakeOtwTransport loginOk() {
        return on("GET", "/login", html("/login", resource("login.html")))
                .on("POST", "/login", html("/voice", "<html>dashboard</html>"))
                .on("GET", "/accounts/details", html("/accounts/details", resource("accounts_details.html")))
                .on("GET", "/voice/sip_trunks", html("/voice/sip_trunks", resource("sip_trunks.html")));
    }

    int count(String method, String path) {
        int n = 0;
        for (Seen s : seen) {
            if (s.method.equals(method) && s.path.equals(path)) {
                n++;
            }
        }
        return n;
    }

    Seen last(String method, String path) {
        Seen out = null;
        for (Seen s : seen) {
            if (s.method.equals(method) && s.path.equals(path)) {
                out = s;
            }
        }
        return out;
    }

    @Override
    public Response execute(Request request) throws IOException {
        seen.add(new Seen(request));
        Deque<Response> q = routes.get(request.method + " " + request.path);
        if (q == null || q.isEmpty()) {
            return new Response(404, request.path, "text/html", "not scripted".getBytes(StandardCharsets.UTF_8));
        }
        return q.size() > 1 ? q.pollFirst() : q.peekFirst();
    }
}
