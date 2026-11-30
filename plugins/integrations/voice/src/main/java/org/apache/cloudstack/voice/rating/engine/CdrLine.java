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
package org.apache.cloudstack.voice.rating.engine;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.voice.spi.CallToRate;

/** Parses OTW CDR CSV lines ({@code Call ID,Date Time,Source,Destination,Duration,State,Direction,Rateplan,Price,...}) for the tester and the tests. */
public final class CdrLine {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** OTW's {@code Date Time} is AEST, a fixed UTC+10 without DST (DESIGN 1.4, {@code voice.cdr.timezone}). */
    static final ZoneOffset AEST = ZoneOffset.ofHours(10);

    public final String callId;
    public final CallToRate call;

    private CdrLine(String callId, CallToRate call) {
        this.callId = callId;
        this.call = call;
    }

    public static boolean isHeader(String line) {
        return line.startsWith("Call ID,");
    }

    /** Splits one CSV line, honouring double quotes. */
    public static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                } else {
                    sb.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                out.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        out.add(sb.toString());
        return out;
    }

    /** @throws IllegalArgumentException when the line is not a CDR row */
    public static CdrLine parse(long cdrId, String line) {
        List<String> f = split(line.trim());
        if (f.size() < 9) {
            throw new IllegalArgumentException("Expected at least 9 comma separated fields: " + line);
        }
        try {
            CallToRate c = new CallToRate();
            c.cdrId = cdrId;
            c.startUtc = LocalDateTime.parse(f.get(1).trim(), TIME).toInstant(AEST);
            c.source = f.get(2).trim();
            c.destination = f.get(3).trim();
            c.durationSeconds = Integer.parseInt(f.get(4).trim());
            c.state = f.get(5).trim();
            c.direction = f.get(6).trim();
            c.rateplan = f.get(7).trim();
            c.costEx = RatingEngine.costEx(new BigDecimal(f.get(8).trim()));
            return new CdrLine(f.get(0).trim(), c);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Not a CDR row (" + e.getMessage() + "): " + line);
        }
    }

    public Instant start() {
        return call.startUtc;
    }
}
