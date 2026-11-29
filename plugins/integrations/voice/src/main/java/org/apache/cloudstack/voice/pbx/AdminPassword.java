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
package org.apache.cloudstack.voice.pbx;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Generates the PSE admin password to Damian's standard (D18): four random words joined by hyphens, one to four of them capitalised, and one
 * digit appended to one word. That satisfies Yeastar's rule (at least 10 characters with an upper-case letter, a lower-case letter and a digit).
 * The word list is the EFF large word list (CC BY 3.0, 7,776 words), minus the entries that contain a hyphen.
 */
public final class AdminPassword {
    private static final String LIST = "/org/apache/cloudstack/voice/pbx/words.txt";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile List<String> words;

    private AdminPassword() {
    }

    private static List<String> words() {
        List<String> w = words;
        if (w == null) {
            List<String> loaded = new ArrayList<>();
            try (InputStream in = AdminPassword.class.getResourceAsStream(LIST);
                    BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.isEmpty()) {
                        loaded.add(line);
                    }
                }
            } catch (IOException | RuntimeException e) {
                throw new IllegalStateException("The password word list is missing", e);
            }
            words = w = loaded;
        }
        return w;
    }

    public static String generate() {
        return generate(RANDOM);
    }

    static String generate(Random rnd) {
        List<String> list = words();
        String[] parts = new String[4];
        for (int i = 0; i < parts.length; i++) {
            parts[i] = list.get(rnd.nextInt(list.size()));
        }
        int capitals = 1 + rnd.nextInt(4);
        boolean[] cap = new boolean[4];
        int set = 0;
        while (set < capitals) {
            int i = rnd.nextInt(4);
            if (!cap[i]) {
                cap[i] = true;
                set++;
            }
        }
        for (int i = 0; i < parts.length; i++) {
            if (cap[i]) {
                parts[i] = Character.toUpperCase(parts[i].charAt(0)) + parts[i].substring(1);
            }
        }
        parts[rnd.nextInt(4)] += rnd.nextInt(10);
        return String.join("-", parts);
    }

    /** A random 16-character secret with upper, lower and digit, for the extension passwords the PBX needs but nobody is meant to know. */
    public static String randomSecret() {
        String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ";
        String lower = "abcdefghijkmnopqrstuvwxyz";
        String digit = "23456789";
        String all = upper + lower + digit;
        char[] c = new char[16];
        c[0] = upper.charAt(RANDOM.nextInt(upper.length()));
        c[1] = lower.charAt(RANDOM.nextInt(lower.length()));
        c[2] = digit.charAt(RANDOM.nextInt(digit.length()));
        for (int i = 3; i < c.length; i++) {
            c[i] = all.charAt(RANDOM.nextInt(all.length()));
        }
        for (int i = c.length - 1; i > 0; i--) {
            int j = RANDOM.nextInt(i + 1);
            char t = c[i];
            c[i] = c[j];
            c[j] = t;
        }
        return new String(c);
    }
}
