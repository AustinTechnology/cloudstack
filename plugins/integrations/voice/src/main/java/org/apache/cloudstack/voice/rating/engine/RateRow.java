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

/** One category of a rate card. In {@code markup} mode only {@link #markupMultiplier} counts. */
public final class RateRow {
    public final String category;
    public final boolean markup;
    public final BigDecimal flagfallEx;
    public final BigDecimal inboundPerMinEx;
    public final BigDecimal outboundPerMinEx;
    public final BigDecimal markupMultiplier;

    public RateRow(String category, boolean markup, BigDecimal flagfallEx, BigDecimal inboundPerMinEx, BigDecimal outboundPerMinEx, BigDecimal markupMultiplier) {
        this.category = category;
        this.markup = markup;
        this.flagfallEx = flagfallEx == null ? BigDecimal.ZERO : flagfallEx;
        this.inboundPerMinEx = inboundPerMinEx == null ? BigDecimal.ZERO : inboundPerMinEx;
        this.outboundPerMinEx = outboundPerMinEx == null ? BigDecimal.ZERO : outboundPerMinEx;
        this.markupMultiplier = markupMultiplier;
    }

    public static RateRow rate(String category, String flagfall, String inPerMin, String outPerMin) {
        return new RateRow(category, false, new BigDecimal(flagfall), new BigDecimal(inPerMin), new BigDecimal(outPerMin), null);
    }

    public static RateRow markup(String category, String multiplier) {
        return new RateRow(category, true, null, null, null, new BigDecimal(multiplier));
    }
}
