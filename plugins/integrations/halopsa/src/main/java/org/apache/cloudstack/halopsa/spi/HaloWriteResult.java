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

/** Result of {@link HaloWriter#submit}. */
public class HaloWriteResult {
    private final long outboxId;
    private final String outboxUuid;
    private final OutboxState state;
    private final Long haloObjectId;
    private final String message;

    public HaloWriteResult(long outboxId, String outboxUuid, OutboxState state, Long haloObjectId, String message) {
        this.outboxId = outboxId;
        this.outboxUuid = outboxUuid;
        this.state = state;
        this.haloObjectId = haloObjectId;
        this.message = message;
    }

    /** {@code 0} when nothing was stored (the feature is off). */
    public long getOutboxId() {
        return outboxId;
    }

    public String getOutboxUuid() {
        return outboxUuid;
    }

    public OutboxState getState() {
        return state;
    }

    /** Halo id of the created or updated object, when known. */
    public Long getHaloObjectId() {
        return haloObjectId;
    }

    public String getMessage() {
        return message;
    }

    public boolean isSuccess() {
        return state == OutboxState.verified || state == OutboxState.no_change || state == OutboxState.dry_run;
    }
}
