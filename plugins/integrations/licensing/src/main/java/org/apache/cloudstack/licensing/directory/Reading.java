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
package org.apache.cloudstack.licensing.directory;

import java.time.Instant;
import java.time.LocalDate;

/** One row of {@code spla_user_count}: the outcome of one read of one source on one GMT day. {@code count} is null for a failed read. */
public final class Reading {
    public static final String OK = "ok";
    public static final String FAILED = "failed";

    public long sourceId;
    public LocalDate day;
    public Instant readAt;
    public String status;
    public Long count;
    public String errorClass;

    public boolean ok() {
        return OK.equals(status);
    }
}
