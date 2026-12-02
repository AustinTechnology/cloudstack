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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;

/** SigV4 against the worked examples of the AWS S3 documentation (access key AKIAIOSFODNN7EXAMPLE, the documented example secret). */
public class SigV4Test {
    private static final String KEY = "AKIAIOSFODNN7EXAMPLE";
    private static final String SECRET = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY";

    @Test
    public void headerSignatureMatchesTheAwsRangeExample() {
        Map<String, String> h = new TreeMap<>();
        h.put("host", "examplebucket.s3.amazonaws.com");
        h.put("range", "bytes=0-9");
        h.put("x-amz-content-sha256", SigV4.EMPTY_SHA256);
        h.put("x-amz-date", "20130524T000000Z");
        String auth = SigV4.authorization("GET", "/test.txt", "", h, SigV4.EMPTY_SHA256, KEY, SECRET, "us-east-1", "s3", "20130524T000000Z");
        assertTrue(auth, auth.endsWith("Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"));
        assertTrue(auth, auth.contains("SignedHeaders=host;range;x-amz-content-sha256;x-amz-date"));
        assertTrue(auth, auth.startsWith("AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request"));
    }

    @Test
    public void presignedQueryMatchesTheAwsExample() {
        String q = SigV4.presignedQuery("examplebucket.s3.amazonaws.com", "/test.txt", new LinkedHashMap<>(), KEY, SECRET, "us-east-1", 86400, "20130524T000000Z");
        assertTrue(q, q.endsWith("X-Amz-Signature=aeeed9bbccd4d02ee5c0109b86d86835f995330da4c265957d157751f604d404"));
        assertTrue(q, q.contains("X-Amz-Credential=AKIAIOSFODNN7EXAMPLE%2F20130524%2Fus-east-1%2Fs3%2Faws4_request"));
    }

    @Test
    public void encodingKeepsSlashInPathsAndEscapesTheRest() {
        assertEquals("runs/d-1/r 2/vm.png".replace(" ", "%20"), SigV4.encode("runs/d-1/r 2/vm.png", true));
        assertEquals("a%2Fb%2Bc~d", SigV4.encode("a/b+c~d", false));
        assertEquals("%C3%A9", SigV4.encode("\u00e9", false));
    }

    @Test
    public void queryIsSortedAndEncoded() {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("versions", "");
        q.put("prefix", "runs/a b");
        assertEquals("prefix=runs%2Fa%20b&versions=", SigV4.canonicalQuery(q));
    }

    @Test
    public void versionListIsParsedForTheExactKeyOnly() {
        String xml = "<ListVersionsResult><Version><Key>runs/a</Key><VersionId>v1</VersionId></Version>"
                + "<Version><Key>runs/a2</Key><VersionId>other</VersionId></Version>"
                + "<DeleteMarker><Key>runs/a</Key><VersionId>m1</VersionId></DeleteMarker></ListVersionsResult>";
        assertEquals(java.util.Arrays.asList("v1", "m1"), S3ObjectStore.versionsOf(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8), "runs/a"));
    }
}
