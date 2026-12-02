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
package org.apache.cloudstack.licensing.directory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** One row of {@code spla_directory_source}: an Entra group whose enabled members are a domain's user count for one or more products (DESIGN 6.1). */
public final class DirectorySource {
    public long id;
    public String uuid;
    public long domainId;
    public String kind = "entra";
    public String tenantId;
    public String groupId;
    public String groupName;
    public String productKeys;
    public boolean enabled = true;
    public Instant created;
    public Long createdBy;
    public Instant removed;

    public List<String> keys() {
        List<String> out = new ArrayList<>();
        if (productKeys != null) {
            for (String k : productKeys.split(",")) {
                if (!k.trim().isEmpty()) {
                    out.add(k.trim());
                }
            }
        }
        return out;
    }
}
