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

/** Async vendor work with bounded polling (DESIGN 1.3 {@code voice_job}). Payloads are redacted before they are stored. */
public interface JobService {
    /** Starts a job and returns its uuid. */
    String start(String resourceType, String resourceUuid, String kind, Mode mode, String requestRedacted, Long userId);

    void step(String jobUuid, String step, String state);

    void vendorRef(String jobUuid, String vendorRef);

    void finish(String jobUuid, JobState state, String result, String error);
}
