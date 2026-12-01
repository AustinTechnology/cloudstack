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
package org.apache.cloudstack.cephcapacity;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import org.apache.cloudstack.cephcapacity.api.response.CephCapacityResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.gson.GsonBuilder;

/**
 * Read-only live run outside the management server: the real client against the mgrs and the real calculator over a
 * listStoragePools (listall=true) export. The password is read from stdin, never from argv.
 * Usage: java -cp ... CephCapacityProbe dashboardUrls prometheusUrls user tlsName listStoragePools.json excludedCsv
 */
public final class CephCapacityProbe {
    private CephCapacityProbe() {
    }

    public static void main(String[] a) throws Exception {
        String password = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        CephSnapshot snap = new CephMgrClient(a[0], a[1], a[2], password, a[3], 20000).fetch();
        JsonNode root = new ObjectMapper().readTree(Files.readAllBytes(Paths.get(a[4])));
        List<CephCapacityCalculator.CsPool> pools = new ArrayList<>();
        for (JsonNode n : root.path("liststoragepoolsresponse").path("storagepool")) {
            CephCapacityCalculator.CsPool p = new CephCapacityCalculator.CsPool();
            p.uuid = n.path("id").asText();
            p.name = n.path("name").asText();
            p.path = n.path("path").asText();
            p.hostScope = "HOST".equals(n.path("scope").asText());
            String backing = n.path("details").path("externalBacking").asText(null);
            p.rbd = "RBD".equals(n.path("type").asText()) || CephCapacityCalculator.isExternalRbd(backing);
            p.dataPoolDetail = CephCapacityCalculator.dataPoolFromDetails(n.path("details").path("rbd_default_data_pool").asText(null), backing);
            p.capacityBytes = n.path("disksizetotal").asLong();
            p.usedBytes = n.path("disksizeused").asLong();
            p.allocatedBytes = n.path("disksizeallocated").asLong();
            pools.add(p);
        }
        CephCapacityResponse r = CephCapacityCalculator.compute(snap, pools, new HashSet<>(Arrays.asList(a[5].split(","))));
        r.setSource(snap.dashboardUrl + " " + snap.prometheusUrl);
        String json = new GsonBuilder().setPrettyPrinting().create().toJson(r);
        System.out.println("{\"listcephcapacityresponse\": {\"cephcapacity\": [" + json + "]}}");
    }
}
