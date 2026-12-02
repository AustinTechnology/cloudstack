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
package org.apache.cloudstack.recoverylabs.restore;

import java.util.List;

/** Persistence of {@code rl_target}. {@link JdbcTargetStore} is the production implementation; tests use an in-memory copy. */
public interface TargetStore {
    List<TargetRow> list();

    TargetRow find(long id);

    TargetRow findByUuid(String uuid);

    long insert(TargetRow t);

    void save(TargetRow t);

    /** Soft delete; the encrypted secret is cleared. */
    void delete(long id);

    /** Internal id of the evidence lane's live worker with this UUID ({@code rl_worker}), or null. */
    Long workerIdByUuid(String uuid);

    /** UUID of the evidence lane's worker with this internal id, or null. */
    String workerUuid(long id);

    /** True while a lab (core's {@code rl_lab}) still points at the target. */
    boolean inUse(long id);
}
