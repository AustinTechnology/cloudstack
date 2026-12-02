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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState;
import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredStateContributor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;

/**
 * The {@code shares} section of the desired state. Contract with the agent (DESIGN 5 as built):
 * <ul>
 * <li>{@code items}: every share that should exist (state creating or ready), with its path, description, ABE flag, quota ({@code quotaBytes}, absent
 * when there is none) and root permission lists plus {@code aclGeneration}. The agent creates what is missing, applies the quota, and adds the root
 * permissions on creation and whenever it sees a new {@code aclGeneration}; it never strips an ACE.</li>
 * <li>{@code remove}: names of shares being deleted; the agent removes the export and then the subvolume, and treats an already absent share as removed.</li>
 * <li>A share that is in neither list is left alone: deletion is never inferred from absence, so a lost row cannot delete customer data.</li>
 * </ul>
 * Shares in state {@code failed} are in neither list until the customer deletes them.
 */
public class SharesDesiredStateContributor implements DesiredStateContributor {
    public static final String SECTION = "shares";
    public static final int VERSION = 1;

    @Inject
    private ShareStore store;

    @Override
    public void contribute(FileServer server, DesiredState state) {
        List<Map<String, Object>> items = new ArrayList<>();
        List<String> remove = new ArrayList<>();
        for (FileShare s : store.listForServer(server.id)) {
            if (FileShare.DELETING.equals(s.state)) {
                remove.add(s.name);
            } else if (FileShare.CREATING.equals(s.state) || FileShare.READY.equals(s.state)) {
                items.add(item(s));
            }
        }
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("version", VERSION);
        section.put("items", items);
        section.put("remove", remove);
        state.section(SECTION, section);
    }

    static Map<String, Object> item(FileShare s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", s.name);
        m.put("path", s.path);
        m.put("description", s.description == null ? "" : s.description);
        m.put("abe", s.abe);
        if (s.quotaBytes != null) {
            m.put("quotaBytes", s.quotaBytes);
        }
        m.put("acl", s.acl.toMap());
        m.put("aclGeneration", s.aclGeneration);
        return m;
    }
}
