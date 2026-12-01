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

import java.util.Map;
import java.util.function.Supplier;

/** Per-domain limits (DESIGN 5.3): a plugin-owned equivalent of CloudStack resource limits. */
public interface LimitService {
    /** Throws a user-visible refusal when {@code used + delta} would exceed the limit. Admins are not exempt. */
    void check(long domainId, LimitType type, long delta);

    /** Runs {@code create} under the per-domain lock after the check, so two concurrent creates cannot both pass. */
    <T> T checkedCreate(long domainId, LimitType type, long delta, Supplier<T> create);

    /** Live usage for the domain and its children. */
    Map<LimitType, Long> usage(long domainId);

    /** The effective maximum; -1 is unlimited. */
    long max(long domainId, LimitType type);
}
