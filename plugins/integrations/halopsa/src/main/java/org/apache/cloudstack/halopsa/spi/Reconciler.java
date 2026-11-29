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

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Read-before-write and readback hooks supplied with every {@link HaloWriteIntent}. Implementations only issue GETs on the supplied
 * client.
 */
public interface Reconciler {

    /** What the pre-write read found. */
    class Before {
        public enum Action { CREATE, UPDATE, NO_CHANGE }

        private final Action action;
        private final String summary;
        private final Long existingId;

        public Before(Action action, String summary, Long existingId) {
            this.action = action;
            this.summary = summary;
            this.existingId = existingId;
        }

        public Action getAction() {
            return action;
        }

        /** Human text such as "would create", "would update qty 4 to 6", "no change". Stored on the outbox row. */
        public String getSummary() {
            return summary;
        }

        /** Id of the existing Halo object when the intent should become an update of it, else {@code null}. */
        public Long getExistingId() {
            return existingId;
        }
    }

    /** Outcome of the post-write readback. */
    class After {
        private final boolean ok;
        private final String detail;
        private final Long objectId;

        public After(boolean ok, String detail, Long objectId) {
            this.ok = ok;
            this.detail = detail;
            this.objectId = objectId;
        }

        public boolean isOk() {
            return ok;
        }

        /** The diff when not ok. */
        public String getDetail() {
            return detail;
        }

        public Long getObjectId() {
            return objectId;
        }
    }

    Before before(HaloClient client);

    /** @param response the parsed write response (first array element when Halo returned an array) */
    After after(HaloClient client, JsonNode response);
}
