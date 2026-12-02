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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState;
import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredStateContributor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesConfig;
import org.apache.commons.lang3.StringUtils;

/**
 * The {@code directory} section of the desired state. It replaces core's two-key placeholder (a contributor runs after core's sections) with
 * the full picture: realm, OU, NetBIOS domain, state, the domain controllers and the optional file share admins group (which the agent adds
 * with full control to every new share root). Never holds the join credentials.
 */
public class DirectoryDesiredStateContributor implements DesiredStateContributor {
    @Inject
    private DirectoryStore store;

    @Override
    public void contribute(FileServer server, DesiredState state) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("realm", StringUtils.defaultString(server.realm));
        m.put("ou", StringUtils.defaultString(server.ou));
        m.put("netbiosDomain", StringUtils.defaultString(server.netbiosDomain));
        m.put("state", server.directoryState);
        List<String> dcs = FileSharesConfig.parseList(server.dnsServers);
        m.put("dcs", dcs);
        m.put("adminGroup", StringUtils.defaultString(store.adminGroup(server.id)));
        state.section("directory", m);
    }
}
