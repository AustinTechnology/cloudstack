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

/** The outcome of rating one call. {@code rateError} is non-null when the call cannot be charged (for example {@code no_offering}). */
public class RatedCall {
    public long cdrId;
    public String category;
    public Long offeringId;
    public BigDecimal chargeEx;
    public int planSeconds;
    public String rateError;
}
