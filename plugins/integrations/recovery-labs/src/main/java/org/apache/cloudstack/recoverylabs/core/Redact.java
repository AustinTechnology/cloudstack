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
package org.apache.cloudstack.recoverylabs.core;

import java.util.regex.Pattern;

/** Text is redacted before it reaches {@code rl_history}, {@code rl_run} messages or a log (DESIGN 2.4). */
public final class Redact {
    private static final Pattern JSON_SECRET = Pattern.compile(
            "(\"[^\"]*(?:password|secret|token|apikey|passwd)[^\"]*\"\\s*:\\s*)(\"(?:[^\"\\\\]|\\\\.)*\"|[^,}\\]\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FORM_SECRET = Pattern.compile("([?&]?[^=&\\s]*(?:password|secret|token|apikey)[^=&\\s]*=)[^&\\s]*", Pattern.CASE_INSENSITIVE);

    private Redact() {
    }

    /** Same as {@link #text}; named for call sites that pass messages that may be null. */
    public static String safe(String s) {
        return text(s);
    }

    public static String text(String s) {
        if (s == null) {
            return null;
        }
        String out = JSON_SECRET.matcher(s).replaceAll("$1\"***\"");
        return FORM_SECRET.matcher(out).replaceAll("$1***");
    }
}
