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
package org.apache.cloudstack.recoverylabs.evidence;

import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;

/**
 * Last-resort file proof from the Veeam restore point itself ({@code StartFlrRestore}, allowed on Proxmox restore points), used only when neither the
 * restored VM's disk nor the guest agent could be read. Whatever it returns is labelled "from restore point, not from restored VM" by the collector.
 * Optional: with no implementation registered the collector reports the file as unavailable.
 */
public interface FlrReader {
    /** The file's artefact, or null when the restore point cannot be browsed for it. May throw; the collector records the reason. */
    Artefact read(LabVmRef vm, FileSpec file);
}
