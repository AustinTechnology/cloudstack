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

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Read-only view of the Halo REST API (DESIGN section 1.4 and 4). Lanes read Halo through this interface and write only through
 * {@link HaloWriter}. Implemented by core: OAuth client credentials, token cache, call budget, 429 backoff, pagination.
 *
 * <p>Conventions the implementation applies for the caller: JSON arrays on writes, the paging triple on lists, the
 * {@code 1899-12-30} date sentinel and {@code 0/-1} "none" ids (see {@code HaloJson}).</p>
 */
public interface HaloClient {

    /** GET {@code /api/<path>}. A 404 returns {@code null}. Throws {@link HaloApiException} on other failures. */
    JsonNode get(String path, Map<String, String> params, CallClass callClass);

    /**
     * Reads every page of a list endpoint ({@code pageinate=true&page_no=N&page_size=M}).
     *
     * @param listKey  the array field of the page object ({@code clients}, {@code tickets}, ...); {@code null} when the endpoint returns a bare array
     * @param pageSize page size, or {@code <= 0} for the endpoint default (100; 50 for {@code /Asset}; 10 for {@code /RecurringInvoice?includelines=true})
     */
    PagedResult page(String path, Map<String, String> params, String listKey, int pageSize, CallClass callClass);

    /** GET {@code /api/<type>/<id>}; {@code null} for 404. */
    JsonNode getById(String type, long id, Map<String, String> params, CallClass callClass);

    /** True when an enabled provider with credentials is configured. */
    boolean isConfigured();
}
