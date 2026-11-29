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

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.commons.lang3.StringEscapeUtils;
import org.apache.commons.lang3.StringUtils;

/** Summary (at most 100 characters) and HTML details of an alert ticket (DESIGN section 8.5). Times are AWST. */
public final class TicketText {
    private static final DateTimeFormatter AWST = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm 'AWST'").withZone(ZoneId.of("Australia/Perth"));

    private TicketText() {
    }

    public static String summary(Rule rule, Signal s) {
        String subject = StringUtils.defaultString(rule.subjectForKey(s.getSubject())).replaceAll("\\s+", " ").trim();
        String label = s.getEntityName() != null && !subject.contains(s.getEntityName()) ? s.getEntityName() + ": " : "";
        return StringUtils.abbreviate("[Austin Cloud] " + label + subject, 100);
    }

    public static String details(Rule rule, Signal s, Instant firstSeen) {
        StringBuilder b = new StringBuilder("<p><b>").append(esc(s.getSubject())).append("</b></p><ul>");
        row(b, "Rule", rule.getName());
        row(b, "Source", s.getSource() + " " + s.getName() + (s.getSourceId() == null ? "" : " #" + s.getSourceId()));
        if (s.getEntityName() != null || s.getEntityUuid() != null) {
            row(b, "Resource", StringUtils.defaultString(s.getEntityName()) + (s.getEntityUuid() == null ? "" : " (" + s.getEntityUuid() + ")"));
        }
        row(b, "Zone", s.getZone());
        row(b, "First seen", AWST.format(firstSeen));
        b.append("</ul>");
        if (StringUtils.isNotBlank(s.getContent()) && !s.getContent().equals(s.getSubject())) {
            b.append("<p>").append(esc(StringUtils.abbreviate(s.getContent(), 2000))).append("</p>");
        }
        return b.append("<p>Raised automatically by the Austin Cloud HaloPSA integration.</p>").toString();
    }

    private static void row(StringBuilder b, String k, String v) {
        if (StringUtils.isNotBlank(v)) {
            b.append("<li>").append(k).append(": ").append(esc(v)).append("</li>");
        }
    }

    private static String esc(String s) {
        return StringEscapeUtils.escapeHtml4(StringUtils.defaultString(s));
    }
}
