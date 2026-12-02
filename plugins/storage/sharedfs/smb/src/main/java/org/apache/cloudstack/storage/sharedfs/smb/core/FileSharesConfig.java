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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.commons.lang3.StringUtils;

/**
 * Core-owned ConfigKeys (DESIGN 3.6). Lanes read these from here and register only their own keys. All keys are {@code Advanced}.
 * An empty allow list or template means "not available": nothing is offered until an admin sets it.
 */
public final class FileSharesConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Boolean> Enabled = new ConfigKey<>(CATEGORY, Boolean.class, "fileshares.enabled", "false",
            "Per-customer File Shares rollout switch. When false, customer commands refuse with 'File Shares is not enabled for this domain', "
                    + "including the stock shared filesystem commands on a file server. Listing still works. Root admins are not affected.",
            true, ConfigKey.Scope.Domain);
    public static final ConfigKey<String> SambaTemplate = new ConfigKey<>(CATEGORY, String.class, "fileshares.samba.template", "",
            "ID or UUID of the template of the Samba file server flavour. Empty: the flavour is not available in the zone.", true, ConfigKey.Scope.Zone);
    public static final ConfigKey<String> WindowsTemplate = new ConfigKey<>(CATEGORY, String.class, "fileshares.windows.template", "",
            "ID or UUID of the template of the Windows file server flavour. Empty: the flavour is not available in the zone.", true, ConfigKey.Scope.Zone);
    public static final ConfigKey<String> ServiceOfferings = new ConfigKey<>(CATEGORY, String.class, "fileshares.service.offerings", "",
            "Comma separated IDs or UUIDs of the service offerings a file server may use (the File Server gateway sizes). Empty: none is allowed.",
            true, ConfigKey.Scope.Zone);
    public static final ConfigKey<String> DiskOfferings = new ConfigKey<>(CATEGORY, String.class, "fileshares.disk.offerings", "",
            "Comma separated IDs or UUIDs of the disk offerings (tiers) a file server data disk may use. Empty: none is allowed.", true, ConfigKey.Scope.Zone);
    public static final ConfigKey<Integer> JobTimeout = new ConfigKey<>(CATEGORY, Integer.class, "fileshares.job.timeout", "600",
            "Seconds a file server job (bootstrap, apply, join, ...) may run before it is marked TimedOut. Restores use fileshares.restore.timeout.", true);
    public static final ConfigKey<Integer> RestoreTimeout = new ConfigKey<>(CATEGORY, Integer.class, "fileshares.restore.timeout", "14400",
            "Seconds a snapshot restore job (a copy that can be large) may run before it is marked TimedOut.", true);
    public static final ConfigKey<String> GatewayPool = new ConfigKey<>(CATEGORY, String.class, "fileshares.gateway.pool", "fileservers",
            "Proxmox pool every file server gateway is put into at create (extension setpool). The extension token's guest-agent role is granted "
                    + "only on this pool, so guest file writes and execs work on gateways and nowhere else. Blank: no pool is set.", true, ConfigKey.Scope.Zone);
    /** The job kind of a snapshot restore; it has its own timeout ({@link #RestoreTimeout}). */
    public static final String RESTORE_JOB_KIND = "snapshot-restore";

    private FileSharesConfig() {
    }

    public static ConfigKey<?>[] keys() {
        return new ConfigKey<?>[] {Enabled, SambaTemplate, WindowsTemplate, ServiceOfferings, DiskOfferings, JobTimeout, RestoreTimeout, GatewayPool};
    }

    /** Seconds a job of this kind may run: restores have their own, longer limit. */
    public static int timeoutFor(String kind) {
        return RESTORE_JOB_KIND.equals(kind) ? RestoreTimeout.value() : JobTimeout.value();
    }

    /** The template key of a flavour; null for an unknown flavour. */
    public static ConfigKey<String> templateKey(String flavor) {
        if ("samba".equals(flavor)) {
            return SambaTemplate;
        }
        if ("windows".equals(flavor)) {
            return WindowsTemplate;
        }
        return null;
    }

    /** Splits a comma separated allow list; blank entries are dropped. */
    public static List<String> parseList(String value) {
        List<String> out = new ArrayList<>();
        if (StringUtils.isBlank(value)) {
            return out;
        }
        for (String s : value.split(",")) {
            if (StringUtils.isNotBlank(s)) {
                out.add(s.trim());
            }
        }
        return out;
    }

    /** True when {@code id} or {@code uuid} is on the allow list. An empty list allows nothing. */
    public static boolean allowed(String list, long id, String uuid) {
        for (String s : parseList(list)) {
            if (s.equalsIgnoreCase(uuid) || s.equals(Long.toString(id))) {
                return true;
            }
        }
        return false;
    }
}
