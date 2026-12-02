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
package org.apache.cloudstack.halopsa.billing.engine;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import org.apache.cloudstack.halopsa.spi.MeterDef;

/** A scripted quantity-only source standing in for Licensing: its meters are QUANTITY, except one PRICED meter to test the kind check. */
public class FakeQuantitySource extends FakeMeterSource {

    public FakeQuantitySource qrow(long domain, String meter, String qty) {
        rows.add(Row.quantity(domain, meter, new BigDecimal(qty)));
        return this;
    }

    @Override
    public String key() {
        return "licensing";
    }

    @Override
    public List<MeterDef> meters() {
        return Arrays.asList(new MeterDef("spla.windows.core", "Windows Server cores", MeterDef.Kind.QUANTITY), new MeterDef("spla.rds.sal", "RDS SAL", MeterDef.Kind.QUANTITY),
                new MeterDef("spla.priced", "A priced meter", MeterDef.Kind.PRICED));
    }
}
