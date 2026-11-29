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
package org.apache.cloudstack.halopsa.provisioning.plan;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the {@code key=value} pairs of an order line description (Q10): name, template, vcpu, ramgb, disk=GB[:tier], network, ip. */
public final class LineParams {
    public static final Set<String> KNOWN = new HashSet<>(Arrays.asList("name", "template", "vcpu", "ramgb", "disk", "network", "ip", "gateway", "netmask"));
    private static final Pattern PAIR = Pattern.compile("([A-Za-z_]+)=(\"[^\"]*\"|[^\\s,;]+)");

    private LineParams() {
    }

    /** Pairs from each text in order; a later text wins. Keys are lower-cased and quotes around a value are removed. */
    public static Map<String, String> parse(String... texts) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String t : texts) {
            if (t == null) {
                continue;
            }
            Matcher m = PAIR.matcher(t);
            while (m.find()) {
                String v = m.group(2);
                if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
                    v = v.substring(1, v.length() - 1);
                }
                out.put(m.group(1).toLowerCase(Locale.ROOT), v.trim());
            }
        }
        return out;
    }

    /** {@code 100} or {@code 100:premium} to {GB, tier}; throws {@link IllegalArgumentException} for anything else. */
    public static String[] disk(String v) {
        String[] p = v.split(":", 2);
        try {
            if (Long.parseLong(p[0].trim()) <= 0) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("disk must be <GB> or <GB>:<tier>, got " + v);
        }
        return new String[] {p[0].trim(), p.length > 1 ? p[1].trim() : null};
    }
}
