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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.net.NetUtils;

/** The {@code fileshares.metrics.allowed} list: literal IP addresses (IPv4 or IPv6) and CIDRs. Names are never resolved. */
final class MetricsAllowlist {
    private static final Pattern LITERAL = Pattern.compile("[0-9A-Fa-f:.]+");

    private MetricsAllowlist() {
    }

    static boolean permits(String list, InetAddress remote) {
        if (remote == null || StringUtils.isBlank(list)) {
            return false;
        }
        for (String entry : list.split("[,\\s]+")) {
            if (entry.isEmpty()) {
                continue;
            }
            if (entry.contains("/")) {
                if (NetUtils.isIpInCidrList(remote, new String[] {entry})) {
                    return true;
                }
            } else if (LITERAL.matcher(entry).matches()) {
                try {
                    if (InetAddress.getByName(entry).equals(remote)) {
                        return true;
                    }
                } catch (UnknownHostException e) {
                    // a malformed entry allows nothing
                    continue;
                }
            }
        }
        return false;
    }
}
