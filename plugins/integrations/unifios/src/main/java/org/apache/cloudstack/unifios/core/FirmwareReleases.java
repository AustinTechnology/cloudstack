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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** The published UniFi OS Server releases from Ubiquiti's firmware API, cached for 10 minutes (DESIGN 5.3). */
public class FirmwareReleases {
    private static final Logger LOG = LogManager.getLogger(FirmwareReleases.class);
    static final String API = "https://fw-update.ubnt.com/api/firmware?filter=eq~~product~~unifi-os-server&filter=eq~~platform~~linux-x64&sort=-version&limit=200";
    private static final Duration TTL = Duration.ofMinutes(10);

    /** One published release. */
    public static final class Release {
        public final String version;
        public final Instant created;

        Release(String version, Instant created) {
            this.version = version;
            this.created = created;
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile List<Release> cached = new ArrayList<>();
    private volatile Instant fetched = Instant.EPOCH;

    /** Every published release, newest first; the last good answer when the API cannot be reached; empty if there has never been one. */
    public synchronized List<Release> published() {
        if (Duration.between(fetched, Instant.now()).compareTo(TTL) < 0) {
            return cached;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(API)).timeout(Duration.ofSeconds(20)).header("User-Agent", "curl/8.5.0").build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                cached = parse(res.body());
                fetched = Instant.now();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | RuntimeException e) {
            LOG.debug("Firmware API not reachable: {}", e.getClass().getSimpleName());
            fetched = Instant.now().minus(TTL).plusSeconds(60);
        }
        return cached;
    }

    static List<Release> parse(String json) {
        List<Release> out = new ArrayList<>();
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!root.has("_embedded")) {
            return out;
        }
        for (JsonElement e : root.getAsJsonObject("_embedded").getAsJsonArray("firmware")) {
            JsonObject f = e.getAsJsonObject();
            String v = f.get("version").getAsString();
            out.add(new Release(v.startsWith("v") ? v.substring(1) : v, f.has("created") ? Instant.parse(f.get("created").getAsString()) : null));
        }
        return out;
    }
}
