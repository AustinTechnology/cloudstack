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

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Controller name rules (DESIGN 2.3, 2.4): a DNS label of 3-32 characters, not reserved, not taken, not in quarantine. */
public final class NameRules {
    /** The answer of {@code checkUniFiOSControllerName}. */
    public enum Reason {
        ok, invalid, reserved, taken, quarantined
    }

    private static final Pattern LABEL = Pattern.compile("^[a-z][a-z0-9-]{1,30}[a-z0-9]$");

    public static final Set<String> BUILT_IN_RESERVED = new LinkedHashSet<>(Arrays.asList(
            "www", "api", "admin", "administrator", "root", "system", "uos", "unifi", "ui", "ubnt", "ingress", "registry", "updater", "controller", "console",
            "setup", "login", "auth", "sso", "mail", "smtp", "ftp", "ns", "ns1", "ns2", "dns", "cdn", "static", "status", "support", "help", "docs", "portal",
            "cloud", "austin", "austincloud", "test", "demo", "kube", "kubernetes", "default", "localhost"));

    private NameRules() {
    }

    /** Input is trimmed and lower-cased; null becomes the empty string. */
    public static String normalise(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isValid(String name) {
        return name != null && LABEL.matcher(name).matches() && !name.contains("--");
    }

    public static Set<String> parseExtra(String csv) {
        Set<String> out = new LinkedHashSet<>();
        if (csv != null) {
            for (String s : csv.split(",")) {
                String t = normalise(s);
                if (!t.isEmpty()) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    /**
     * @param name the normalised name
     * @param extraReserved the {@code unifios.reserved.names} list
     * @param taken true while a controller row holds the name (any state up to and including retained)
     * @param quarantined true while a purged controller's name is still in quarantine
     */
    public static Reason check(String name, Set<String> extraReserved, Predicate<String> taken, Predicate<String> quarantined) {
        if (!isValid(name)) {
            return Reason.invalid;
        }
        if (BUILT_IN_RESERVED.contains(name) || (extraReserved != null && extraReserved.contains(name))) {
            return Reason.reserved;
        }
        if (taken.test(name)) {
            return Reason.taken;
        }
        if (quarantined.test(name)) {
            return Reason.quarantined;
        }
        return Reason.ok;
    }

    public static String hostname(String name, String baseDomain) {
        return name + "." + baseDomain;
    }

    public static String namespace(String name) {
        return "uos-" + name;
    }
}
