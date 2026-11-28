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
package org.apache.cloudstack.halopsa.core;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;

import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.Mode;

/**
 * Effective mode = the lower of {@code halopsa.write.mode} and the feature's own key (DESIGN P16). A missing or unreadable feature key means
 * {@code OFF}; an unreadable global key means {@code DRYRUN}. Values are cached for 5 s so a hot path does not hit the database.
 */
public class FeatureModesImpl implements FeatureModes {
    private static final long TTL_MS = 5_000L;

    private final Function<String, String> keyReader;
    private final java.util.function.Supplier<String> globalReader;
    private final Map<Feature, Mode> cache = new EnumMap<>(Feature.class);
    private final Map<Feature, Long> cachedAt = new EnumMap<>(Feature.class);

    /** @param keyReader reads a configuration value by name (null when absent); @param globalReader the value of {@code halopsa.write.mode} */
    public FeatureModesImpl(Function<String, String> keyReader, java.util.function.Supplier<String> globalReader) {
        this.keyReader = keyReader;
        this.globalReader = globalReader;
    }

    @Override
    public synchronized Mode modeFor(Feature feature) {
        long now = System.currentTimeMillis();
        Long at = cachedAt.get(feature);
        if (at != null && now - at < TTL_MS) {
            return cache.get(feature);
        }
        Mode m = compute(feature);
        cache.put(feature, m);
        cachedAt.put(feature, now);
        return m;
    }

    Mode compute(Feature feature) {
        Mode global = Mode.parse(safe(globalReader::get), Mode.DRYRUN);
        if (feature.configKey() == null) {
            return global;
        }
        Mode own = Mode.parse(safe(() -> keyReader.apply(feature.configKey())), Mode.OFF);
        return Mode.lower(global, own);
    }

    private static String safe(java.util.function.Supplier<String> s) {
        try {
            return s.get();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
