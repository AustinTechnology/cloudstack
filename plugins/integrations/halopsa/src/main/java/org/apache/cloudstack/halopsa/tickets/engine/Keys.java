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
package org.apache.cloudstack.halopsa.tickets.engine;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Matcher;

import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;

/** Dedupe keys (DESIGN section 8.3): {@code cs:<rule uuid 8>:<entity uuid | sha1(alert name + scopes + normalised subject)>}, at most 100 characters. */
public final class Keys {
    public static final int MAX = 100;

    private Keys() {
    }

    public static String dedupeKey(Rule rule, Signal s) {
        String prefix = "cs:" + shortId(rule) + ":";
        String entity = s.getEntityUuid();
        if (entity == null && rule.getKeyRegex() != null) {
            Matcher m = rule.getKeyRegex().matcher(rule.subjectForKey(s.getSubject()));
            if (m.find() && m.groupCount() >= 1 && m.group(1) != null) {
                entity = m.group(1).trim().toLowerCase(Locale.ROOT);
            }
        }
        if (entity == null) {
            StringBuilder b = new StringBuilder(String.valueOf(s.getName())).append('|');
            for (String[] sc : s.getScopes()) {
                b.append(sc[0]).append('=').append(sc[1]).append(',');
            }
            b.append('|').append(normalise(rule.subjectForKey(s.getSubject())));
            entity = sha1(b.toString());
        }
        String key = prefix + entity;
        return key.length() <= MAX ? key : prefix + sha1(entity);
    }

    public static String floodKey(java.time.Instant now) {
        return "cs:flood:" + java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHH").withZone(java.time.ZoneOffset.UTC).format(now);
    }

    static String shortId(Rule r) {
        String u = r.getUuid() == null ? "0" : r.getUuid();
        return u.length() > 8 ? u.substring(0, 8) : u;
    }

    /**
     * Lower case, whitespace collapsed, percentages and decimal figures replaced so that a changing reading does not make a new key. Whole numbers are kept:
     * in an alert text they are usually an id ("Host down, 32"), and merging those would hide a second host behind the first ticket.
     */
    static String normalise(String subject) {
        String t = subject == null ? "" : subject.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
        return t.replaceAll("\\b\\d+(\\.\\d+)?%|\\b\\d+\\.\\d+\\b", "#");
    }

    public static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) {
                b.append(String.format("%02x", x));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
