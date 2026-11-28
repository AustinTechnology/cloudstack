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

/** Billing quantity key: the SKU map row id (the billing lane's {@code halo_sku_map.id}) and the Halo catalogue item. */
public class SkuKey {
    private final long skuMapId;
    private final long haloItemId;

    public SkuKey(long skuMapId, long haloItemId) {
        this.skuMapId = skuMapId;
        this.haloItemId = haloItemId;
    }

    public long getSkuMapId() {
        return skuMapId;
    }

    public long getHaloItemId() {
        return haloItemId;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SkuKey)) {
            return false;
        }
        SkuKey k = (SkuKey) o;
        return skuMapId == k.skuMapId && haloItemId == k.haloItemId;
    }

    @Override
    public int hashCode() {
        return Objects.hash(skuMapId, haloItemId);
    }
}
