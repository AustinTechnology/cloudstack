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
package org.apache.cloudstack.recoverylabs.spi;

import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckResult;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VerifierRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;

/** Sandbox lane: the ephemeral one-NIC verifier VM, driven only through the guest agent (DESIGN 6.2). */
public interface Verifier {
    VerifierRef create(RunRef run, VlanLease lease);

    /** Runs one check once. Never throws for a failed check; a failure is a {@code CheckResult} with {@code passed=false}. */
    CheckResult run(VerifierRef verifier, CheckSpec check);

    void destroy(VerifierRef verifier);
}
