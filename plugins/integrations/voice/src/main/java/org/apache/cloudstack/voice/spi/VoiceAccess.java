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

import org.apache.cloudstack.framework.config.ConfigKey;

/**
 * The role rules every Voice command shares (DESIGN 5.1), so no lane re-implements them. Refusals are user-visible
 * {@code ServerApiException}s. Admin-only commands do not need this: they use {@code authorized={RoleType.Admin}}.
 * <ul>
 * <li><b>C (read)</b>: {@link #requireRead}: the subject's domain is visible to the caller (own domain, plus children for a Domain Admin) and
 * {@code voice.enabled} is true for it. Root Admin always passes.</li>
 * <li><b>E (customer edit)</b>: {@link #requireEdit}: C, and the caller is a Domain Admin or Admin. Users are read-only (D15).</li>
 * <li><b>E[key]</b>: {@link #requireSwitch}: E, and the Domain-scoped switch is true on the subject's domain. Root Admin always passes.</li>
 * </ul>
 */
public interface VoiceAccess {
    boolean isRootAdmin();

    long callerDomainId();

    Long callerUserId();

    boolean visibleDomain(long domainId);

    boolean enabledFor(long domainId);

    /** C as a boolean, for list commands that filter instead of refusing. A null domain (an unassigned subject) is Root Admin only. */
    boolean mayRead(Long domainId);

    void requireRead(Long domainId);

    void requireEdit(long domainId);

    void requireSwitch(long domainId, ConfigKey<Boolean> key);
}
