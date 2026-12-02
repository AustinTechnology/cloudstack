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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.util.regex.Pattern;

/** Payloads are redacted before they reach {@code fileshare_job}, {@code fileshare_event} or a log (DESIGN 6.2). */
public final class Redact {
    private static final Pattern JSON_SECRET = Pattern.compile(
            "(\"[^\"]*(?:password|secret|token|passwd|api_key|keytab)[^\"]*\"\\s*:\\s*)(\"[^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+\"|[^,}\\]\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FORM_SECRET = Pattern.compile("([?&]?[^=&\\s]*(?:password|secret|token|keytab)[^=&\\s]*=)[^&\\s]*", Pattern.CASE_INSENSITIVE);

    private Redact() {
    }

    public static String text(String s) {
        if (s == null) {
            return null;
        }
        String out = JSON_SECRET.matcher(s).replaceAll("$1\"***\"");
        return FORM_SECRET.matcher(out).replaceAll("$1***");
    }
}
