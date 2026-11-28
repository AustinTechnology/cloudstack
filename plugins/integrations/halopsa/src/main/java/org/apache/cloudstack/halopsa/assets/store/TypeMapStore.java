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
package org.apache.cloudstack.halopsa.assets.store;

import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;

/** Reads and writes the one {@code halo_asset_type_map} row of a resource type. */
public class TypeMapStore {
    public AssetTypeMap load() {
        return load(VmSnapshot.TYPE);
    }

    public AssetTypeMap load(String resourceType) {
        AssetTypeMap m = new AssetTypeMap();
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_asset_type_map WHERE resource_type = ?", resourceType);
        if (r != null) {
            m.assetTypeId = r.lng("halo_asset_type_id");
            m.keyFieldId = r.lng("key_field_id");
            m.inactiveStatusId = r.lng("inactive_status_id");
            m.enabled = r.bool("enabled");
            m.fieldMap = AssetTypeMap.parseFieldMap(r.str("field_map_json"));
        }
        return m;
    }

    public void save(String resourceType, AssetTypeMap m) {
        HaloDb.update("INSERT INTO cloud.halo_asset_type_map (resource_type, halo_asset_type_id, key_field_id, field_map_json, inactive_status_id, enabled) VALUES (?,?,?,?,?,?) \n"
                + "ON DUPLICATE KEY UPDATE halo_asset_type_id = VALUES(halo_asset_type_id), key_field_id = VALUES(key_field_id), field_map_json = VALUES(field_map_json), \n"
                + "inactive_status_id = VALUES(inactive_status_id), enabled = VALUES(enabled)",
                resourceType, m.assetTypeId, m.keyFieldId, m.fieldMapJson(), m.inactiveStatusId, m.enabled);
    }
}
