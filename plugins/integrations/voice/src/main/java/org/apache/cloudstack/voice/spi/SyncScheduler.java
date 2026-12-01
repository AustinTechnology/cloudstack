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

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * One scheduled executor per stream and target; every run takes {@code GlobalLock("voice.<stream>.<target>")} (DESIGN 3.1).
 * {@code interval} is read on every tick (zero disables the stream).
 */
public interface SyncScheduler {
    /** Streams with a zero interval that run only through {@code runVoiceSync}, never on a provider being added or enabled. */
    Set<String> ON_REQUEST = Collections.singleton("cdr_history");

    /** Registers a stream that runs once for each target id returned by {@code targets} (providers, PBXs; {@code [0]} for a global one). */
    void register(String stream, Supplier<List<Long>> targets, Supplier<Duration> interval, SyncTask task);

    /** Runs the stream once now for all its targets, on its own executor. False when unknown or already running. */
    boolean runNow(String stream);

    List<String> streams();
}
