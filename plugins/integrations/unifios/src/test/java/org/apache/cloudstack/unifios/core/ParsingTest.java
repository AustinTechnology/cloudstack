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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.unifios.cluster.KubeconfigReader;
import org.apache.cloudstack.unifios.reconcile.PodView;
import org.apache.cloudstack.unifios.setup.BackupStaging;
import org.junit.Test;

import com.cloud.exception.InvalidParameterValueException;
import com.google.gson.JsonParser;

public class ParsingTest {

    @Test
    public void firmwareApiAnswer() {
        List<FirmwareReleases.Release> r = FirmwareReleases.parse("{\"_embedded\":{\"firmware\":["
                + "{\"version\":\"v5.1.42\",\"created\":\"2026-09-10T13:48:20Z\",\"channel\":\"release\"},"
                + "{\"version\":\"v5.1.40\",\"created\":\"2026-09-02T14:33:19Z\"}]}}");
        assertEquals(2, r.size());
        assertEquals("5.1.42", r.get(0).version);
        assertEquals(Instant.parse("2026-09-10T13:48:20Z"), r.get(0).created);
        assertTrue(FirmwareReleases.parse("{}").isEmpty());
    }

    @Test
    public void podFacts() {
        PodView p = PodView.from(JsonParser.parseString("{\"metadata\":{\"name\":\"uos-0\"},\"spec\":{\"nodeName\":\"w1\"},\"status\":{\"phase\":\"Running\","
                + "\"conditions\":[{\"type\":\"Ready\",\"status\":\"True\"},{\"type\":\"PodScheduled\",\"status\":\"True\"}],"
                + "\"containerStatuses\":[{\"name\":\"uos\",\"restartCount\":2,\"image\":\"localhost:30500/uosserver:5.1.42\",\"state\":{\"running\":{}}},"
                + "{\"name\":\"supervisor\",\"restartCount\":9,\"state\":{\"running\":{}}}]}}").getAsJsonObject());
        assertEquals("w1", p.nodeName);
        assertTrue(p.isRunning() && p.ready);
        assertEquals(2, p.restartCount);
        assertEquals("localhost:30500/uosserver:5.1.42", p.image);
        PodView bad = PodView.from(JsonParser.parseString("{\"metadata\":{\"name\":\"uos-0\",\"deletionTimestamp\":\"x\"},\"status\":{\"phase\":\"Pending\","
                + "\"conditions\":[{\"type\":\"PodScheduled\",\"status\":\"False\",\"reason\":\"Unschedulable\"}],"
                + "\"containerStatuses\":[{\"name\":\"uos\",\"state\":{\"waiting\":{\"reason\":\"ImagePullBackOff\"}}}]}}").getAsJsonObject());
        assertEquals("Unschedulable", bad.unschedulableReason);
        assertEquals("ImagePullBackOff", bad.waitingReason);
        assertTrue(bad.terminating);
        assertFalse(bad.isRunning());
    }

    @Test
    public void kubeconfigOfACksCluster() {
        String ca = java.util.Base64.getEncoder().encodeToString("CA-PEM".getBytes());
        String crt = java.util.Base64.getEncoder().encodeToString("CRT-PEM".getBytes());
        String key = java.util.Base64.getEncoder().encodeToString("KEY-PEM".getBytes());
        String yaml = "apiVersion: v1\nclusters:\n- cluster:\n    certificate-authority-data: " + ca + "\n    server: https://103.153.30.212:6443\n  name: kubernetes\n"
                + "users:\n- name: kubernetes-admin\n  user:\n    client-certificate-data: " + crt + "\n    client-key-data: " + key + "\n";
        KubeconfigReader k = KubeconfigReader.parse(yaml);
        assertEquals("https://103.153.30.212:6443", k.server);
        assertEquals("CA-PEM", k.caPem);
        assertEquals("CRT-PEM", k.clientCertPem);
        assertEquals("KEY-PEM", k.clientKeyPem);
        String detail = java.util.Base64.getEncoder().encodeToString(yaml.getBytes());
        assertEquals(yaml, KubeconfigReader.fromDetail(detail));
    }

    @Test(expected = IllegalArgumentException.class)
    public void aTokenOnlyKubeconfigIsRefused() {
        KubeconfigReader.parse("users:\n- name: x\n  user:\n    token: abc\n");
    }

    @Test
    public void backupFileKindsAndSha() {
        assertEquals("unf", BackupStaging.kindOf("Site.UNF"));
        assertEquals("unifi", BackupStaging.kindOf("console.unifi"));
        try {
            BackupStaging.kindOf("backup.zip");
            org.junit.Assert.fail();
        } catch (InvalidParameterValueException expected) {
            // fine
        }
        assertTrue(BackupStaging.validSha256("a".repeat(64)));
        assertFalse(BackupStaging.validSha256("xyz"));
        assertFalse(BackupStaging.validSha256(null));
    }
}
