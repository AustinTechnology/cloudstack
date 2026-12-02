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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

/** What a stored verifier script may be (DESIGN 6.3): a name a job can refer to, a body of at most 64 KiB, a timeout of at most 300 s. */
public final class ScriptRules {
    public static final int MAX_BYTES = CheckScripts.SCRIPT_CAP;
    public static final int MAX_TIMEOUT_SEC = CheckScripts.SCRIPT_TIMEOUT_MAX;
    public static final Set<String> INTERPRETERS = new HashSet<>(Arrays.asList("sh", "powershell"));
    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");

    private ScriptRules() {
    }

    public static String name(String name) {
        if (name == null || !NAME.matcher(name.trim()).matches()) {
            throw new IllegalArgumentException("A script name is 1 to 64 letters, digits, dots, dashes or underscores, starting with a letter or digit");
        }
        return name.trim();
    }

    public static String body(String body) {
        if (StringUtils.isBlank(body)) {
            throw new IllegalArgumentException("The script body is empty");
        }
        if (body.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("The script body contains a NUL character");
        }
        String clean = body.replace("\r\n", "\n");
        if (clean.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("The script body is larger than 64 KiB");
        }
        return clean;
    }

    public static String interpreter(String value) {
        String v = StringUtils.defaultIfBlank(value, "sh").trim().toLowerCase(java.util.Locale.ROOT);
        if (!INTERPRETERS.contains(v)) {
            throw new IllegalArgumentException("interpreter is sh (runs on the verifier or a Linux guest) or powershell (a Windows guest)");
        }
        return v;
    }

    public static int timeout(Integer value) {
        int v = value == null ? MAX_TIMEOUT_SEC : value;
        if (v < 1 || v > MAX_TIMEOUT_SEC) {
            throw new IllegalArgumentException("timeoutsec is 1 to " + MAX_TIMEOUT_SEC);
        }
        return v;
    }

    public static String description(String d) {
        return d == null ? null : StringUtils.abbreviate(d.trim(), 500);
    }
}
