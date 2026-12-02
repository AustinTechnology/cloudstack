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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.commons.lang3.StringUtils;

/**
 * Which VLAN ids may join the lab pool (DESIGN 6.1). A lab VLAN must never be one CloudStack can hand to a customer network or one a host, storage
 * or public network already uses, so {@code addRecoveryLabVlans} refuses a VLAN that is inside any physical network's guest range, used by any
 * CloudStack network, a fixed never-use VLAN ({@link #NEVER_USE}), or a management, storage or public VLAN. Pure: the facts come from
 * {@link NetworkFacts}.
 */
public final class VlanRules {
    /** Never accepted, whatever the configuration says (the card's fixed rule). */
    public static final int ALWAYS_REFUSED = 300;
    /**
     * A customer's live VLAN on P1/P3 (a VPC private gateway and customer VMs): never a lab VLAN, even if the CloudStack network that carries it is
     * renamed or removed and the other checks stop seeing it (L2-1, 2 Dec 2026).
     */
    public static final int CUSTOMER_LIVE_1100 = 1100;
    /** VLAN id to why it is never accepted, whatever the configuration or CloudStack says. */
    public static final Map<Integer, String> NEVER_USE;

    static {
        Map<Integer, String> m = new TreeMap<>();
        m.put(ALWAYS_REFUSED, "VLAN " + ALWAYS_REFUSED + " is never used for a lab");
        m.put(CUSTOMER_LIVE_1100, "VLAN " + CUSTOMER_LIVE_1100 + " is never used for a lab: it is a customer's live network");
        NEVER_USE = Collections.unmodifiableMap(m);
    }
    public static final int MIN_VLAN = 2;
    public static final int MAX_VLAN = 4094;
    /** A pool is a handful of VLANs; this only stops a typo such as 1-4094 from filling the table. */
    public static final int MAX_PER_REQUEST = 256;

    private VlanRules() {
    }

    /** An inclusive range of VLAN ids with a label for the refusal message. */
    public static final class Range {
        public final int low;
        public final int high;
        public final String label;

        public Range(int low, int high, String label) {
            this.low = low;
            this.high = high;
            this.label = label;
        }

        public boolean contains(int vlan) {
            return vlan >= low && vlan <= high;
        }
    }

    /** What CloudStack and the configuration already use. */
    public interface NetworkFacts {
        /** The guest VLAN range of every physical network. */
        List<Range> guestRanges();

        /** VLAN id to the name of a CloudStack network that carries it. */
        Map<Integer, String> networkVlans();

        /** VLAN id to why it is reserved: management, storage and public VLANs, from CloudStack and from the configured list. */
        Map<Integer, String> reservedVlans();
    }

    /** Parses {@code 1101-1108, 1110} into sorted, distinct ids. Throws {@link IllegalArgumentException} with a message the admin can act on. */
    public static List<Integer> parse(String spec) {
        if (StringUtils.isBlank(spec)) {
            throw new IllegalArgumentException("Give at least one VLAN id, for example 1101-1108");
        }
        TreeSet<Integer> out = new TreeSet<>();
        for (String raw : spec.split("[,;\\s]+")) {
            String part = raw.trim();
            if (part.isEmpty()) {
                continue;
            }
            int dash = part.indexOf('-');
            int lo;
            int hi;
            try {
                if (dash < 0) {
                    lo = Integer.parseInt(part);
                    hi = lo;
                } else {
                    lo = Integer.parseInt(part.substring(0, dash).trim());
                    hi = Integer.parseInt(part.substring(dash + 1).trim());
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + part + "' is not a VLAN id or a range such as 1101-1108");
            }
            if (lo > hi) {
                throw new IllegalArgumentException("The range " + part + " is backwards");
            }
            if (lo < MIN_VLAN || hi > MAX_VLAN) {
                throw new IllegalArgumentException("VLAN ids run from " + MIN_VLAN + " to " + MAX_VLAN + ": " + part);
            }
            if (hi - lo + 1 > MAX_PER_REQUEST || out.size() + (hi - lo + 1) > MAX_PER_REQUEST) {
                throw new IllegalArgumentException("At most " + MAX_PER_REQUEST + " VLANs per request");
            }
            for (int v = lo; v <= hi; v++) {
                out.add(v);
            }
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("Give at least one VLAN id, for example 1101-1108");
        }
        return new ArrayList<>(out);
    }

    /** Parses a comma list of ids that may be empty (the configured reserved list). Bad entries are skipped. */
    public static List<Integer> parseLenient(String spec) {
        List<Integer> out = new ArrayList<>();
        if (StringUtils.isBlank(spec)) {
            return out;
        }
        for (String part : spec.split("[,;\\s]+")) {
            try {
                out.addAll(parse(part));
            } catch (IllegalArgumentException e) {
                // a bad entry in a setting must not block the whole pool: it only reserves less
            }
        }
        return out;
    }

    /** One message per refused VLAN; empty means every VLAN may join the pool. */
    public static List<String> refusals(List<Integer> vlans, NetworkFacts facts) {
        List<String> out = new ArrayList<>();
        List<Range> ranges = facts.guestRanges();
        Map<Integer, String> networks = facts.networkVlans();
        Map<Integer, String> reserved = facts.reservedVlans();
        for (int v : vlans) {
            if (NEVER_USE.containsKey(v)) {
                out.add(NEVER_USE.get(v));
                continue;
            }
            String why = null;
            for (Range r : ranges) {
                if (r.contains(v)) {
                    why = "VLAN " + v + " is inside the guest VLAN range " + r.low + "-" + r.high + " of " + r.label + ", so CloudStack could give it to a customer";
                    break;
                }
            }
            if (why == null && networks.containsKey(v)) {
                why = "VLAN " + v + " is used by the CloudStack network " + networks.get(v);
            }
            if (why == null && reserved.containsKey(v)) {
                why = "VLAN " + v + " is reserved: " + reserved.get(v);
            }
            if (why != null) {
                out.add(why);
            }
        }
        return out;
    }
}
