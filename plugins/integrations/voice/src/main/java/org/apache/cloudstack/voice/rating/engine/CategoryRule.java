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

import java.util.regex.Pattern;

/**
 * One row of {@code voice_category_rule}. Null regexes match anything. A regex matches when it is found anywhere in the value
 * (anchor with {@code ^} and {@code $}); a null rateplan, destination or source is treated as the empty string.
 */
public final class CategoryRule {
    public final long id;
    public final int priority;
    public final String direction;
    public final String category;
    private final Pattern rateplan;
    private final Pattern destination;
    private final Pattern source;

    public CategoryRule(long id, int priority, String direction, String rateplanRegex, String destinationRegex, String sourceRegex, String category) {
        this.id = id;
        this.priority = priority;
        this.direction = direction;
        this.category = category;
        this.rateplan = compile(rateplanRegex);
        this.destination = compile(destinationRegex);
        this.source = compile(sourceRegex);
    }

    private static Pattern compile(String regex) {
        return regex == null || regex.isEmpty() ? null : Pattern.compile(regex);
    }

    /** Throws {@link java.util.regex.PatternSyntaxException} for a bad regex; the admin API uses it to refuse a rule. */
    public static void validate(String regex) {
        compile(regex);
    }

    public boolean matches(String dir, String rateplanValue, String destinationValue, String sourceValue) {
        return (direction == null || direction.equals(dir)) && find(rateplan, rateplanValue) && find(destination, destinationValue) && find(source, sourceValue);
    }

    private static boolean find(Pattern p, String v) {
        return p == null || p.matcher(v == null ? "" : v).find();
    }
}
