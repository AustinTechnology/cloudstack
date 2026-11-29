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
package org.apache.cloudstack.voice.core;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.commons.lang3.StringUtils;

/**
 * DESIGN 9.5: refuses when the area is off, records only in dryrun, and in live with a non-empty {@code voice.write.allowlist} refuses
 * any key that is not on it. That keeps the lab, which shares the production OTW account, from touching customer objects even through a bug.
 */
public class WriteGuardImpl implements WriteGuard {
    private final Function<Area, String> modeOf;
    private final Supplier<String> allowlist;

    /** Spring constructor: reads the live ConfigKeys. */
    public WriteGuardImpl() {
        this(a -> {
            switch (a) {
                case NUMBERS:
                    return VoiceConfig.NumbersMode.value();
                case ORDERING:
                    return VoiceConfig.OrderingMode.value();
                case PBX:
                    return VoiceConfig.PbxMode.value();
                case PHONES:
                    return VoiceConfig.PhonesMode.value();
                default:
                    return null;
            }
        }, VoiceConfig.WriteAllowlist::value);
    }

    public WriteGuardImpl(Function<Area, String> modeOf, Supplier<String> allowlist) {
        this.modeOf = modeOf;
        this.allowlist = allowlist;
    }

    @Override
    public Mode mode(Area area) {
        if (area.modeKey() == null) {
            throw new IllegalArgumentException("Area " + area + " has no write mode");
        }
        return Mode.parse(modeOf.apply(area));
    }

    @Override
    public Verdict check(Area area, Collection<String> targetKeys) {
        Mode m = mode(area);
        if (m == Mode.OFF) {
            throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Voice " + area.id() + " writes are off (" + area.modeKey() + "=off)");
        }
        if (m == Mode.DRYRUN) {
            return Verdict.RECORD_ONLY;
        }
        Set<String> allowed = new HashSet<>();
        for (String k : StringUtils.split(StringUtils.defaultString(allowlist.get()), ',')) {
            if (!k.trim().isEmpty()) {
                allowed.add(k.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (!allowed.isEmpty()) {
            for (String key : targetKeys) {
                if (!allowed.contains(key.toLowerCase(Locale.ROOT))) {
                    throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR,
                            "Refused: " + key + " is not on voice.write.allowlist (this environment only writes to the listed vendor objects)");
                }
            }
        }
        return Verdict.SEND;
    }
}
