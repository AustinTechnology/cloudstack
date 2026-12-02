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

import java.util.List;

import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;

/** Evidence lane: console screenshot and file extraction through the lab worker (DESIGN 7). */
public interface EvidenceCollector {
    /** A PNG of the VM's console. May throw; the engine records a warning and goes on. */
    Artefact screenshot(LabVmRef vm);

    /** One artefact per file, in the same order. A file that cannot be read comes back with {@code meta["unavailable"]=<reason>}, never as a pass. */
    List<Artefact> extract(LabVmRef vm, List<FileSpec> files);
}
