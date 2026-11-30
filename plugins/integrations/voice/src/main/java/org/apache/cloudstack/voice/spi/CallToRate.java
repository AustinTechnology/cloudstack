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
package org.apache.cloudstack.voice.spi;

import java.math.BigDecimal;
import java.time.Instant;

/** One CDR as the rating engine sees it. Money is BigDecimal everywhere (DESIGN 1.1). */
public class CallToRate {
    public long cdrId;
    public Instant startUtc;
    /** {@code in} or {@code out}. */
    public String direction;
    public int durationSeconds;
    public String rateplan;
    public String source;
    public String destination;
    public String state;
    /** OTW's cost to Austin, ex GST ({@code price_inc / 1.1}, 6 dp). */
    public BigDecimal costEx;
    public Long trunkId;
    public Long domainId;
    /** Seconds of the plan allowance already used in the period before this call; null when the plan has none. */
    public Integer allowanceUsedSeconds;
}
