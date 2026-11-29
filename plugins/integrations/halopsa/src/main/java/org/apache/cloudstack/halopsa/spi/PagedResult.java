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

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Result of a paged Halo list read. When {@link #isIncomplete()} is true a later page failed, so callers must treat absence of
 * an object as "unknown" and never act on it.
 */
public class PagedResult {
    private final List<JsonNode> rows;
    private final boolean incomplete;
    private final long recordCount;

    public PagedResult(List<JsonNode> rows, boolean incomplete, long recordCount) {
        this.rows = rows;
        this.incomplete = incomplete;
        this.recordCount = recordCount;
    }

    public List<JsonNode> getRows() {
        return rows;
    }

    public boolean isIncomplete() {
        return incomplete;
    }

    /** Halo's {@code record_count} from the first page, or -1 when it did not return one. */
    public long getRecordCount() {
        return recordCount;
    }
}
