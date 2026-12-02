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

import java.net.URI;
import java.time.Duration;

/** The evidence bucket as the store sees it. {@link S3ObjectStore} talks to Ceph RGW; tests use an in-memory copy. Failures are runtime exceptions. */
public interface ObjectStoreClient {
    /** Writes the object and returns the ETag the store reports (the MD5 of the body for a single-part upload). */
    String put(String key, byte[] data, String contentType);

    /** The object's bytes, or null when it does not exist. */
    byte[] get(String key);

    /** Removes every version and delete marker of the key (the bucket has versioning on, so a plain delete would leave the data). Missing is success. */
    void deleteAllVersions(String key);

    /** A presigned GET URL on the public endpoint, or null when no public endpoint is configured (Q9): the caller then streams the bytes itself. */
    URI presignGet(String key, Duration ttl);

    /** Throws when the bucket cannot be reached or the keys are refused. */
    void checkBucket();

    /** True when a public endpoint is configured. */
    boolean hasPublicEndpoint();
}
