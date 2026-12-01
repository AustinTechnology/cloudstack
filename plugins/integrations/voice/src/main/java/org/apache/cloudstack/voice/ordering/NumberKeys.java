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
package org.apache.cloudstack.voice.ordering;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Number strings as the portal writes them, turned into the keys Voice assigns by: an E.164 number without the plus ({@code 61862884915}),
 * or a range pattern ({@code 6186170507#}: each {@code #} is one free digit). The portal's ranges are written as {@code 0861690000-0861690099}.
 */
public final class NumberKeys {
    private static final Pattern KEY = Pattern.compile("^61[0-9]{7,10}#{0,3}$");
    private static final Pattern RANGE = Pattern.compile("^([0-9]+)\\s*-\\s*([0-9]+)$");

    private NumberKeys() {
    }

    /** Splits a comma, semicolon or space separated list into keys; a token that cannot be turned into a key is skipped. */
    public static List<String> keys(String numbers) {
        List<String> out = new ArrayList<>();
        if (numbers == null) {
            return out;
        }
        Matcher m = Pattern.compile("[0-9#]+(?:\\s*-\\s*[0-9]+)?").matcher(numbers);
        while (m.find()) {
            String k = key(m.group());
            if (k != null && !out.contains(k)) {
                out.add(k);
            }
        }
        return out;
    }

    /** One number or range to its key, or null when it is none of the known shapes. Mobile numbers (04, 614) are not handled by Voice and have no key. */
    public static String key(String token) {
        String k = rawKey(token);
        return k != null && k.startsWith("614") ? null : k;
    }

    private static String rawKey(String token) {
        String t = token == null ? "" : token.trim();
        if (KEY.matcher(t).matches()) {
            return t;
        }
        Matcher r = RANGE.matcher(t);
        if (r.matches()) {
            String a = e164(r.group(1));
            String b = e164(r.group(2));
            if (a == null || b == null || a.length() != b.length()) {
                return null;
            }
            int n = 0;
            while (n < a.length() && n < 3 && a.charAt(a.length() - 1 - n) == '0' && b.charAt(b.length() - 1 - n) == '9') {
                n++;
            }
            if (n == 0) {
                return null;
            }
            String head = a.substring(0, a.length() - n);
            // the digits before the block must match, and the block must be the whole 0..9 span
            if (!head.equals(b.substring(0, b.length() - n))) {
                return null;
            }
            return head + "#".repeat(n);
        }
        return e164(t);
    }

    private static String e164(String digits) {
        if (!digits.matches("[0-9]+")) {
            return null;
        }
        if (digits.startsWith("61") && digits.length() == 11) {
            return digits;
        }
        if (digits.startsWith("0") && digits.length() == 10) {
            return "61" + digits.substring(1);
        }
        if ((digits.startsWith("1300") || digits.startsWith("1800")) && digits.length() == 10) {
            return "61" + digits;
        }
        if (digits.length() == 6 && digits.startsWith("13")) {
            return "61" + digits;
        }
        return null;
    }

    /** How many numbers a key stands for. */
    public static int size(String key) {
        int n = 0;
        for (int i = key.length() - 1; i >= 0 && key.charAt(i) == '#'; i--) {
            n++;
        }
        return (int) Math.pow(10, n);
    }

    public static int size(List<String> keys) {
        int s = 0;
        for (String k : keys) {
            s += size(k);
        }
        return s;
    }
}
