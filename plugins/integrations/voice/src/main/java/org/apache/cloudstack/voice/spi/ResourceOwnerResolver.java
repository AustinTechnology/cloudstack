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

/**
 * Tells core which domain a Voice resource belongs to, so the History and Jobs lists can be limited to the caller's own resources.
 * Each lane implements one for its own resource types (trunk, number, dialplan, order, port, phone, offering...); core handles pbx.
 * A resource nobody resolves is visible to Root Admin only.
 */
public interface ResourceOwnerResolver {
    boolean handles(String resourceType);

    /** The owning domain of the resource at the moment, or null when it has none. */
    Long domainOf(String resourceType, String resourceUuid);
}
