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
import java.util.Set;

import org.apache.cloudstack.recoverylabs.spi.RlValues.OrphanRef;

/** A lane that can look at a target (restore lane: PVE pool, VMID range, Veeam sessions, RBD images) for things no live run owns. */
public interface OrphanScanner {
    /** @param ownedExtRefs the {@code ext_ref} of every resource row of a run that is still live; those are not orphans */
    List<OrphanRef> scan(Set<String> ownedExtRefs);

    /** Deletes one orphan the scanner reported. Returns true when verified gone. */
    boolean purge(OrphanRef orphan);
}
