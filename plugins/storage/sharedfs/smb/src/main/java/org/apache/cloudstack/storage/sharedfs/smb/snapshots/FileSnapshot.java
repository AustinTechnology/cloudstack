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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import java.time.Instant;

/** A row of {@code fileshare_snapshot}. */
public class FileSnapshot {
    public static final String CREATING = "creating";
    public static final String READY = "ready";
    public static final String DELETING = "deleting";
    public static final String FAILED = "failed";
    public static final String SCHEDULED = "scheduled";
    public static final String MANUAL = "manual";

    public long id;
    public String uuid;
    public long serverId;
    public String token;
    public String kind;
    public String state;
    public String description;
    public Long userId;
    public Instant created;

    /** The point in time the snapshot shows: the instant the token names. */
    public Instant time() {
        Instant t = SnapshotSchedule.parseToken(token);
        return t == null ? created : t;
    }
}
