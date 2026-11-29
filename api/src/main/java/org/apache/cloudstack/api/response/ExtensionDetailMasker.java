// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to You under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.apache.cloudstack.api.response;

import java.util.LinkedHashMap;
import java.util.regex.Pattern;
import java.util.Map;
import java.util.Locale;

/** Sanitizes extension detail maps at the API response boundary. */
public final class ExtensionDetailMasker {
    private static final Pattern REF = Pattern.compile("hvmigrate/[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}/(?:winrm|smb|ssh)");
    private static final String MASK = "********";

    private ExtensionDetailMasker() {
    }

    static Map<String, String> mask(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return values;
        }
        Map<String, String> safe = new LinkedHashMap<>();
        values.forEach((name, value) -> {
            if (name == null) return;
            String kind = migrationKind(name);
            boolean visible = kind != null ? validReference(value, kind) : !isReference(name) && !isSensitiveName(name);
            safe.put(name, visible ? value : MASK);
        });
        return safe;
    }

    private static String migrationKind(String name) {
        if (name == null) return null;
        String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        switch (key) {
            case "winrmcredentialref": case "winrmcredentialreference": return "winrm";
            case "smbcredentialref": case "smbcredentialreference": return "smb";
            case "sshprivatekeyref": case "sshprivatekeyreference": return "ssh";
            default: return null;
        }
    }

    private static boolean validReference(String value, String kind) {
        return value != null && REF.matcher(value).matches() && value.endsWith("/" + kind);
    }

    /** Validate reserved migration fields before persisting user-supplied details. */
    public static void validateForStorage(String name, String value) {
        String kind = migrationKind(name);
        if (kind != null && !validReference(value, kind)) {
            throw new IllegalArgumentException("Invalid migration credential reference");
        }
    }

    private static boolean isReference(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).replace('-', '_');
        return normalized.endsWith("_ref") || normalized.endsWith("_reference");
    }

    private static boolean isSensitiveName(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return normalized.contains("password") || normalized.contains("secret") || normalized.contains("token")
                || normalized.contains("sshkey") || normalized.contains("privatekey") || normalized.contains("credential");
    }
}
