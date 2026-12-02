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
package org.apache.cloudstack.unifios.setup;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.function.Supplier;

import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeApi.Reply;
import org.apache.cloudstack.unifios.kube.KubeException;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Talks to an unclaimed UniFi OS Server through the apiserver pod proxy (DESIGN 3.6, 6.3): {@code https:uos-0:443}, so the console is never reachable
 * from the internet while it is unclaimed. The platform does no logins at all; a failed login must never be retried in a loop (BACKUP-IMPORT).
 */
public class ConsoleClient {
    public static final String POD = "uos-0";
    public static final String NULL_USER = "00000000-0000-0000-0000-000000000000";
    private static final int SHORT = 30;
    private static final int UPLOAD = 120;
    /** {@code /api/setup} and the restore start return only after the console has built the owner and restarted its applications (about 60 s on a Small console). */
    private static final int SETUP = 240;

    private final KubeApi api;
    private final String namespace;

    public ConsoleClient(KubeApi api, String namespace) {
        this.api = api;
        this.namespace = namespace;
    }

    private Reply call(String method, String path, String contentType, String body, int timeout) {
        Supplier<InputStream> s = body == null ? null : () -> new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        return api.proxy(namespace, POD, "https", 443, method, path, contentType, s, body == null ? -1 : body.getBytes(StandardCharsets.UTF_8).length, timeout);
    }

    /** {@code GET /api/system}, or null when the console does not answer with JSON yet. */
    public JsonObject system() {
        try {
            Reply r = call("GET", "/api/system", null, null, SHORT);
            return r.ok() ? JsonParser.parseString(r.text()).getAsJsonObject() : null;
        } catch (KubeException | IllegalStateException | com.google.gson.JsonParseException e) {
            return null;
        }
    }

    /** True when the console answered and reports {@code isSetup:false}. */
    public boolean isUnclaimed() {
        JsonObject s = system();
        return s != null && s.has("isSetup") && !s.get("isSetup").getAsBoolean();
    }

    /**
     * True when the console answered and no longer reports {@code isSetup:false}. A real console (Network 10.5.67 / UniFi OS Server) puts
     * {@code isSetup:false} in {@code /api/system} only while it is unclaimed; after setup the field is gone (a configured prototype answers without it
     * too), so a missing field means claimed. [Lab, DESIGN 10.4 item 8: observed on cks-test-137]
     */
    public boolean isClaimed() {
        JsonObject s = system();
        return s != null && !(s.has("isSetup") && !s.get("isSetup").getAsBoolean());
    }

    /** The setupData object used by {@code /api/setup} and the restore call. {@code autoUpdates} must stay out (BACKUP-IMPORT). */
    public static JsonObject setupData(String consoleName, String username, String password) {
        JsonObject d = new JsonObject();
        d.addProperty("name", consoleName);
        d.addProperty("username", username);
        d.addProperty("password", password);
        d.addProperty("timezone", "Australia/Perth");
        d.addProperty("country", 36);
        d.addProperty("sendDiagnostics", "anonymous");
        d.addProperty("updateFirmware", false);
        return d;
    }

    /** {@code POST /api/setup}: creates the local owner. */
    public void claim(JsonObject setupData) {
        Reply r = call("POST", "/api/setup", "application/json", setupData.toString(), SETUP);
        if (!r.ok()) {
            throw new KubeException(r.status, "The console refused setup with HTTP " + r.status);
        }
    }

    /**
     * {@code POST /api/backup/upload} as multipart (field {@code backup} with the original file name, text field {@code userId}); returns the upload id.
     *
     * @param content the raw backup bytes, streamed from the staging table
     */
    public String upload(String filename, long size, Supplier<InputStream> content) {
        String boundary = "----uos" + Long.toHexString(System.nanoTime());
        byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"userId\"\r\n\r\n" + NULL_USER + "\r\n--" + boundary
                + "\r\nContent-Disposition: form-data; name=\"backup\"; filename=\"" + safeName(filename) + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        Supplier<InputStream> body = () -> new SequenceInputStream(Collections.enumeration(java.util.Arrays.asList(new ByteArrayInputStream(head), content.get(),
                new ByteArrayInputStream(tail))));
        Reply r = api.proxy(namespace, POD, "https", 443, "POST", "/api/backup/upload", "multipart/form-data; boundary=" + boundary, body,
                head.length + size + tail.length, UPLOAD);
        if (!r.ok()) {
            throw new KubeException(r.status, "The console refused the backup upload with HTTP " + r.status);
        }
        JsonObject o = JsonParser.parseString(r.text()).getAsJsonObject();
        if (!o.has("id")) {
            throw new KubeException(r.status, "The console accepted the upload but returned no id");
        }
        return o.get("id").getAsString();
    }

    private static String safeName(String f) {
        return f.replaceAll("[^A-Za-z0-9._ -]", "_");
    }

    /** {@code POST /api/backup/setup/restore/<id>}: starts the restore, which runs asynchronously. */
    public void restore(String uploadId, JsonObject setupData) {
        JsonObject b = new JsonObject();
        b.addProperty("restoreSettings", true);
        b.add("setupData", setupData);
        Reply r = call("POST", "/api/backup/setup/restore/" + uploadId, "application/json", b.toString(), SETUP);
        if (!r.ok()) {
            throw new KubeException(r.status, "The console refused the restore with HTTP " + r.status);
        }
    }

    /** {@code GET /api/backup/setup/restore/progress}: {@code {restoreProgress, restoreState}}; null when unreadable. */
    public JsonObject progress() {
        try {
            Reply r = call("GET", "/api/backup/setup/restore/progress", null, null, SHORT);
            return r.ok() ? JsonParser.parseString(r.text()).getAsJsonObject() : null;
        } catch (KubeException | IllegalStateException | com.google.gson.JsonParseException e) {
            return null;
        }
    }

    /** {@code POST /api/setup/backup}: releases the console's wait for the setup client's acknowledgement. */
    public void acknowledge() {
        call("POST", "/api/setup/backup", "application/json", "{}", SHORT);
    }
}
