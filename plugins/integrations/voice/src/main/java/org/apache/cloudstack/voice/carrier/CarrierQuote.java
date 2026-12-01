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
package org.apache.cloudstack.voice.carrier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** A quote is free; confirming it is billable. The confirm fields are internal and never sent to a client. */
public class CarrierQuote {
    /** {@code geographic}, {@code 1300}, {@code 1800} or {@code mobile}. */
    public String kind;
    public String pricePerMonth;
    public String setupFee;
    public int rangeSize = 1;
    public String confirmAction;
    public List<String[]> confirmFields = new ArrayList<>();
    public Instant created = Instant.now();
}
