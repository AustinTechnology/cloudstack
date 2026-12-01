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
package org.apache.cloudstack.voice.phones;

import java.time.Instant;
import java.util.List;

/** One deskphone, keyed by MAC (DESIGN 7.5). {@code pbxId} is null while a phone is between PBXs after a failed move. */
public class PhoneRow {
    public static final String ACTIVE = "Active";
    public static final String MISSING = "Missing";
    public static final String REMOVED = "Removed";

    public long id;
    public String uuid;
    public String mac;
    public String vendor = "Yealink";
    public String model;
    public String firmware;
    public String templateName;
    public Long pbxId;
    public Long pbxPhoneId;
    public String extNumber;
    public String extName;
    public String method;
    public String regStatus;
    public String state = ACTIVE;
    public int missedPolls;
    public Instant firstSeen;
    public Instant lastSeen;
    public Instant removed;

    /** A move job that is still waiting for the phone to appear on the target PBX. */
    public static class PendingMove {
        public final String jobUuid;
        public final String phoneUuid;
        public final Instant started;
        public final String state;

        public PendingMove(String jobUuid, String phoneUuid, Instant started, String state) {
            this.jobUuid = jobUuid;
            this.phoneUuid = phoneUuid;
            this.started = started;
            this.state = state;
        }
    }

    public interface Store {
        PhoneRow byUuid(String uuid);

        PhoneRow byMac(String mac);

        List<PhoneRow> all(boolean includeRemoved);

        List<PhoneRow> ofPbx(long pbxId);

        /** Inserts the row and sets its {@code id}. */
        void insert(PhoneRow r);

        /** Writes every mutable column of the row (found by id). */
        void update(PhoneRow r);

        /** Move jobs started after {@code since} that are Running or TimedOut. */
        List<PendingMove> pendingMoves(Instant since);

        PendingMove pendingMove(String jobUuid);
    }

    /** Dotted-number compare for firmware strings such as 96.86.0.20; non-numeric parts compare as text. */
    public static int compareFirmware(String a, String b) {
        String[] x = a.split("[.-]");
        String[] y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            String p = i < x.length ? x[i] : "0";
            String q = i < y.length ? y[i] : "0";
            int c = p.matches("\\d+") && q.matches("\\d+") ? Long.compare(Long.parseLong(p), Long.parseLong(q)) : p.compareTo(q);
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }
}
