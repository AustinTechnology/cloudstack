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
package org.apache.cloudstack.halopsa.spi;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * An external priced-meter source (Voice is the first). HaloPSA stays the single writer to Halo: it asks the source what to bill per client
 * and period, plans and writes the Halo lines, and tells the source which snapshot was applied. All calls are made from HaloPSA's billing
 * run threads; {@link #read} may store a snapshot, so HaloPSA calls it once per source per preview.
 */
public interface BillingMeterSource {

    /** Stable source key, for example {@code voice}. */
    String key();

    /**
     * The meters this source can supply. An {@code EXTERNAL} SKU names one in its filter, {@code {"meter":"voice.calls"}}: model {@code priced} for a
     * {@code PRICED} meter, model {@code subscription} for a {@code QUANTITY} meter.
     */
    List<MeterDef> meters();

    /** Whether the period can be billed for the domain now, or why not. A source with several reasons returns all of them. */
    Readiness ready(BillingPeriod p, long domainId);

    /** The rows to bill for the period, all domains, and the key identifying exactly this selection. */
    Snapshot read(BillingPeriod p);

    /**
     * HaloPSA verified the written lines of these domains: freeze the snapshot. Called only after a LIVE apply, never in dry-run. Idempotent:
     * a repeated call (a re-applied run) must not fail. May throw when the snapshot is no longer valid (superseded); HaloPSA then reports the
     * client's lines as a conflict needing a new preview.
     */
    void applied(String snapshotKey, String runUuid, Set<Long> domainIds);

    /** Source-specific go-live guard. While false, HaloPSA refuses to write this source's lines in LIVE mode (dry-run is unaffected). */
    boolean liveAllowed();

    /** Ready, or the reasons it is not. */
    final class Readiness {
        private static final Readiness OK = new Readiness(true, Collections.<String>emptyList());
        private final boolean ready;
        private final List<String> reasons;

        private Readiness(boolean ready, List<String> reasons) {
            this.ready = ready;
            this.reasons = Collections.unmodifiableList(new ArrayList<>(reasons));
        }

        public static Readiness ok() {
            return OK;
        }

        public static Readiness blocked(List<String> reasons) {
            if (reasons == null || reasons.isEmpty()) {
                throw new IllegalArgumentException("a blocked readiness needs at least one reason");
            }
            return new Readiness(false, reasons);
        }

        public static Readiness blocked(String reason) {
            return blocked(Collections.singletonList(reason));
        }

        public boolean isReady() {
            return ready;
        }

        public List<String> reasons() {
            return reasons;
        }
    }

    /**
     * One row to bill: a domain's quantity of a meter at a unit price (ex GST) with the description for the Halo line. For a {@link MeterDef.Kind#QUANTITY}
     * meter {@code unitPriceEx} and {@code description} are null and ignored: use {@link #quantity}.
     */
    final class Row {
        private final long domainId;
        private final String meterKey;
        private final BigDecimal quantity;
        private final BigDecimal unitPriceEx;
        private final String description;

        public Row(long domainId, String meterKey, BigDecimal quantity, BigDecimal unitPriceEx, String description) {
            this.domainId = domainId;
            this.meterKey = meterKey;
            this.quantity = quantity;
            this.unitPriceEx = unitPriceEx;
            this.description = description;
        }

        /** A row of a QUANTITY meter: no price and no description. */
        public static Row quantity(long domainId, String meterKey, BigDecimal quantity) {
            return new Row(domainId, meterKey, quantity, null, null);
        }

        public long domainId() {
            return domainId;
        }

        public String meterKey() {
            return meterKey;
        }

        public BigDecimal quantity() {
            return quantity;
        }

        public BigDecimal unitPriceEx() {
            return unitPriceEx;
        }

        public String description() {
            return description;
        }
    }

    /** The rows of one {@link #read} and its key. */
    final class Snapshot {
        private final String snapshotKey;
        private final List<Row> rows;

        public Snapshot(String snapshotKey, List<Row> rows) {
            this.snapshotKey = snapshotKey;
            this.rows = Collections.unmodifiableList(new ArrayList<>(rows));
        }

        public String snapshotKey() {
            return snapshotKey;
        }

        public List<Row> rows() {
            return rows;
        }
    }
}
