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

import java.time.Instant;
import java.util.List;

/** Dated subject to domain mapping (DESIGN 4). Rows are never edited, only ended or voided; windows never overlap per subject. */
public interface AssignmentService {
    /** The domain owning the subject at {@code instant}, or null. Exact keys beat range patterns ({@code 6186170507#}). */
    Long resolve(SubjectType type, String subjectKey, Instant instant);

    OwnerRef owner(SubjectType type, Long providerId, String subjectKey, Instant instant);

    /** Starts an assignment; ends none. Throws when a window already covers {@code from} for the subject. */
    AssignmentRow assign(SubjectType type, Long providerId, String subjectKey, long domainId, boolean shared, Instant from, Long actorUserId);

    /** Ends the open assignment at {@code at}. Returns false when there was none. */
    boolean end(SubjectType type, Long providerId, String subjectKey, Instant at, Long actorUserId);

    List<AssignmentRow> list(SubjectType type, Long domainId);
}
