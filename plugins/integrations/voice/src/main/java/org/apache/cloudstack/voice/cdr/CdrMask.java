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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The {@code DivertReason} header of a diverted leg (DESIGN 6.2 item 6): parse the diverting DID first, then store the header masked. */
public final class CdrMask {
    private static final Pattern DIVERT_USER = Pattern.compile("sip:\\+?(\\d{6,15})@", Pattern.CASE_INSENSITIVE);
    private static final Pattern IPV4 = Pattern.compile("\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?\\b");
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{5,}");

    private CdrMask() {
    }

    /** The diverting number as E.164 digits without a plus ({@code 61882730550}), or null. A national number ({@code 0882730550}) gets {@code 61}. */
    public static String divertDid(String reason) {
        if (reason == null) {
            return null;
        }
        Matcher m = DIVERT_USER.matcher(reason);
        if (!m.find()) {
            return null;
        }
        String d = m.group(1);
        if (d.startsWith("0") && d.length() == 10) {
            return "61" + d.substring(1);
        }
        return d;
    }

    /** Digits beyond the first four become {@code x}, and IP addresses are removed. */
    public static String mask(String reason) {
        if (reason == null || reason.isEmpty()) {
            return null;
        }
        String s = IPV4.matcher(reason).replaceAll("x.x.x.x");
        Matcher m = LONG_DIGITS.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String d = m.group();
            m.appendReplacement(sb, d.substring(0, 4) + "x".repeat(d.length() - 4));
        }
        m.appendTail(sb);
        return sb.length() > 255 ? sb.substring(0, 255) : sb.toString();
    }
}
