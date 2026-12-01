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
package org.apache.cloudstack.voice.numbers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.voice.spi.Destination;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Destination lists as JSON (the shape the destination editor sends and the cache stores) and the one-line forms used in History. */
public final class NumbersJson {
    private static final ObjectMapper MAPPER = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private NumbersJson() {
    }

    public static String toJson(List<Destination> list) {
        try {
            return MAPPER.writeValueAsString(list == null ? new ArrayList<Destination>() : list);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot serialise destinations", e);
        }
    }

    /** Parses a destination list; a blank string is the empty list. Throws {@link IllegalArgumentException} for anything that is not a JSON array of destinations. */
    public static List<Destination> parse(String json) {
        if (StringUtils.isBlank(json)) {
            return new ArrayList<>();
        }
        try {
            List<Destination> l = MAPPER.readValue(json, new TypeReference<List<Destination>>() { });
            return l == null ? new ArrayList<>() : l;
        } catch (IOException e) {
            throw new IllegalArgumentException("The destinations are not a valid JSON list");
        }
    }

    /** {@code SIP/76778, PSTN/61412345678} style summary for History and the job request. */
    public static String summary(List<Destination> list) {
        List<String> parts = new ArrayList<>();
        for (Destination d : list == null ? new ArrayList<Destination>() : list) {
            parts.add(d.type == null ? "?" : d.type.name().toLowerCase() + (StringUtils.isBlank(d.target) ? "" : ":" + d.target));
        }
        return parts.isEmpty() ? "(none)" : String.join(", ", parts);
    }
}
