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

import java.util.Collection;

/** Runs before every vendor write (DESIGN 9.5): refuses when the area is off, records only in dryrun, enforces the lab allowlist in live. */
public interface WriteGuard {
    enum Verdict { SEND, RECORD_ONLY }

    /** Returns SEND in live mode, RECORD_ONLY in dryrun. Throws a user-visible refusal when off or when a key is not on the allowlist. */
    Verdict check(Area area, Collection<String> targetKeys);

    Mode mode(Area area);
}
