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

import java.util.Objects;

/**
 * One meter of an external source, for example {@code voice.calls}. A {@link Kind#PRICED} meter supplies quantity, unit price and description
 * (it is billed by an {@code EXTERNAL/PRICED} SKU); a {@link Kind#QUANTITY} meter supplies quantity only (an {@code EXTERNAL/SUBSCRIPTION} SKU):
 * Halo owns the price and the line text, and HaloPSA writes only the quantity.
 */
public final class MeterDef {
    /** What a meter's rows carry. */
    public enum Kind { QUANTITY, PRICED }

    private final String meterKey;
    private final String label;
    private final Kind kind;

    /** A PRICED meter (the original constructor, so existing sources such as Voice are unchanged). */
    public MeterDef(String meterKey, String label) {
        this(meterKey, label, Kind.PRICED);
    }

    public MeterDef(String meterKey, String label, Kind kind) {
        this.meterKey = Objects.requireNonNull(meterKey);
        this.label = label == null ? meterKey : label;
        this.kind = Objects.requireNonNull(kind);
    }

    public Kind kind() {
        return kind;
    }

    public String meterKey() {
        return meterKey;
    }

    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return meterKey;
    }
}
