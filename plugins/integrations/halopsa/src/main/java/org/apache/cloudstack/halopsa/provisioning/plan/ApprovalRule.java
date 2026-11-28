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
package org.apache.cloudstack.halopsa.provisioning.plan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Halo-side approval predicate (Q9), for example {@code quote.approvalstate=2 AND so.status IN (0)}. Terms are joined by AND; fields are
 * {@code quote.approvalstate}, {@code quote.status}, {@code so.status} and {@code so.open_status}; the operator is {@code =} or {@code IN (a,b)}.
 * A rule that mentions a quote field needs a linked quote that points back at the order.
 */
public final class ApprovalRule {
    private static final Pattern TERM = Pattern.compile("^\\s*([a-z_.]+)\\s*(?:=\\s*(-?\\d+)|\\s+in\\s*\\(([^)]*)\\))\\s*$");

    private static final class Term {
        private final String field;
        private final Set<Integer> values;

        Term(String field, Set<Integer> values) {
            this.field = field;
            this.values = values;
        }
    }

    private final List<Term> terms;
    private final boolean needsQuote;
    private final String text;

    private ApprovalRule(List<Term> terms, String text) {
        this.terms = terms;
        this.text = text;
        boolean q = false;
        for (Term t : terms) {
            q |= t.field.startsWith("quote.");
        }
        this.needsQuote = q;
    }

    public static ApprovalRule parse(String rule) {
        if (rule == null || rule.trim().isEmpty()) {
            throw new IllegalArgumentException("The approval rule is empty");
        }
        List<Term> terms = new ArrayList<>();
        for (String part : rule.toLowerCase(Locale.ROOT).split("\\s+and\\s+")) {
            Matcher m = TERM.matcher(part);
            if (!m.matches()) {
                throw new IllegalArgumentException("Cannot read approval rule term: " + part.trim());
            }
            String field = m.group(1);
            if (!field.equals("quote.approvalstate") && !field.equals("quote.status") && !field.equals("so.status") && !field.equals("so.open_status")) {
                throw new IllegalArgumentException("Unknown approval rule field: " + field);
            }
            Set<Integer> values = new HashSet<>();
            if (m.group(2) != null) {
                values.add(Integer.parseInt(m.group(2)));
            } else {
                for (String v : m.group(3).split(",")) {
                    if (!v.trim().isEmpty()) {
                        values.add(Integer.parseInt(v.trim()));
                    }
                }
            }
            if (values.isEmpty()) {
                throw new IllegalArgumentException("Empty value list in approval rule term: " + part.trim());
            }
            terms.add(new Term(field, values));
        }
        return new ApprovalRule(terms, rule.trim());
    }

    public boolean needsQuote() {
        return needsQuote;
    }

    /** Why the order is not approved yet, or {@code null} when the rule holds. */
    public String explain(SoView so, QuoteView quote) {
        if (needsQuote && quote == null) {
            return "the sales order has no linked quote";
        }
        if (needsQuote && !quote.linksTo(so)) {
            return "quote " + quote.id + " does not link back to this sales order and client";
        }
        for (Term t : terms) {
            int v;
            switch (t.field) {
                case "quote.approvalstate":
                    v = quote.approvalState;
                    break;
                case "quote.status":
                    v = quote.status;
                    break;
                case "so.status":
                    v = so.status;
                    break;
                default:
                    v = so.openStatus;
                    break;
            }
            if (!t.values.contains(v)) {
                return t.field + " is " + v + ", the rule needs " + t.values;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return text;
    }
}
