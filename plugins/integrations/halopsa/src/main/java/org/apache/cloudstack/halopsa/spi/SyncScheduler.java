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

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Poll framework. {@code register} gives the stream its own single-thread executor, a {@code ManagedContextRunnable}, a
 * {@code GlobalLock("halopsa.<stream>")} (one management server works a stream at a time) and a persisted cursor row in
 * {@code halo_sync_cursor}. The interval is re-read after every run, so a changed ConfigKey applies without a restart.
 * A stream that fails more than three cycles in a row raises a type 121 alert (and another when it recovers).
 */
public interface SyncScheduler {
    void register(String stream, Supplier<Duration> interval, SyncTask task);

    /** Runs the stream once now on its own executor (used by {@code runHaloSync} and by webhook hints). Returns false when unknown or already running. */
    boolean runNow(String stream);

    java.util.List<String> streams();
}
