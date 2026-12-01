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
package org.apache.cloudstack.voice.cdr;

import java.time.Instant;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

/**
 * Attribution of a call to a domain, trunk and number at the time of the call (DESIGN 6.2 item 5). Pure: every fact comes from {@link Lookups}.
 *
 * <ul>
 * <li>Outbound: {@code SipAuthUser} to its trunk ({@code sipauth}). Blank and a diverting number in {@code DivertReason}: that number's DID
 * ({@code divert_did}), a PSTN-forwarding leg rated as an outbound call (D16). Otherwise {@code Source} equal to exactly one trunk's caller ID
 * ({@code cid}). When that trunk is shared, or nothing matched, {@code Source} as an assigned DID ({@code source_did}, longest prefix).</li>
 * <li>Inbound: {@code Destination} as an assigned DID ({@code dest_did}).</li>
 * <li>Nothing matched: {@code none}, no domain.</li>
 * </ul>
 */
public final class CdrAttributor {
    private CdrAttributor() {
    }

    /** What the attributor needs to know; implemented over the assignment service and the numbers tables, and by fakes in tests. */
    public interface Lookups {
        /** The owner of a SIP user's trunk at {@code at}, or null. */
        Owner trunkOwner(String sipUser, Instant at);

        /** The owner of a number (E.164 digits) at {@code at}; exact beats a range pattern, longest prefix wins. */
        Owner didOwner(String number, Instant at);

        /** Trunk ids by SIP user, or null when the numbers lane has no such trunk. */
        Long trunkId(String sipUser);

        /** SIP users of the trunks whose caller ID is {@code cid}. */
        List<String> sipUsersByCallerId(String cid);

        /** The DID row for a number, or its covering range; null when unknown. */
        Long didId(String number);

        /** The trunk whose offering rates calls and prices of a number (DESIGN 6.4), or null. */
        Long ratingTrunk(String number, Instant at);
    }

    /** A domain and whether the subject is shared between domains. */
    public static final class Owner {
        public final long domainId;
        public final boolean shared;

        public Owner(long domainId, boolean shared) {
            this.domainId = domainId;
            this.shared = shared;
        }
    }

    /** The result; {@code how} is one of the {@code voice_cdr.attribution} enum values. */
    public static final class Result {
        public final Long domainId;
        public final Long trunkId;
        public final Long didId;
        public final String how;

        Result(Long domainId, Long trunkId, Long didId, String how) {
            this.domainId = domainId;
            this.trunkId = trunkId;
            this.didId = didId;
            this.how = how;
        }

        public boolean attributed() {
            return domainId != null;
        }
    }

    private static final Result NONE = new Result(null, null, null, "none");

    public static Result attribute(Lookups l, boolean outbound, String source, String destination, String sipAuthUser, String divertDid, Instant at) {
        if (!outbound) {
            return viaDid(l, destination, at, "dest_did");
        }
        if (StringUtils.isNotBlank(sipAuthUser)) {
            Owner o = l.trunkOwner(sipAuthUser, at);
            if (o != null) {
                return new Result(o.domainId, l.trunkId(sipAuthUser), l.didId(source), "sipauth");
            }
        } else if (StringUtils.isNotBlank(divertDid)) {
            Result r = viaDid(l, divertDid, at, "divert_did");
            if (r.attributed()) {
                return r;
            }
        }
        if (StringUtils.isNotBlank(source)) {
            List<String> users = l.sipUsersByCallerId(source);
            if (users != null && users.size() == 1) {
                Owner o = l.trunkOwner(users.get(0), at);
                if (o != null) {
                    if (!o.shared) {
                        return new Result(o.domainId, l.trunkId(users.get(0)), l.didId(source), "cid");
                    }
                }
            }
        }
        return viaDid(l, source, at, "source_did");
    }

    private static Result viaDid(Lookups l, String number, Instant at, String how) {
        if (StringUtils.isBlank(number)) {
            return NONE;
        }
        Owner o = l.didOwner(number, at);
        if (o == null) {
            return NONE;
        }
        return new Result(o.domainId, l.ratingTrunk(number, at), l.didId(number), how);
    }
}
