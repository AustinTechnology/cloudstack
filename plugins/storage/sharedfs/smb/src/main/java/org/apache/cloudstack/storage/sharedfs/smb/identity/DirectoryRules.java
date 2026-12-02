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

import java.util.List;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

/**
 * Input rules of the directory commands (DESIGN 6.1). Each method returns the cleaned value or throws {@link IllegalArgumentException} with
 * a message that is safe to show. The password is only checked, never echoed.
 */
public final class DirectoryRules {
    public static final int MAX_DCS = 4;
    private static final Pattern REALM = Pattern.compile("^(?=.{3,253}$)[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");
    private static final Pattern OU = Pattern.compile("^[^\\p{Cntrl}\"\\\\;|&$`<>]{1,255}$");
    private static final Pattern ACCOUNT_BAD = Pattern.compile("[\\p{Cntrl}\"/\\[\\]:;|=,+*?<>%]");
    private static final Pattern GROUP = Pattern.compile("^[^\\p{Cntrl}\"/\\[\\]:;|=+*?<>%]{1,128}$");

    private DirectoryRules() {
    }

    /** A DNS name of the AD domain with at least two labels, for example {@code corp.example.com}; returned in lower case. */
    public static String realm(String value) {
        String v = StringUtils.trimToEmpty(value);
        if (!REALM.matcher(v).matches()) {
            throw new IllegalArgumentException("The domain must be the DNS name of your Active Directory domain with at least two labels, for example corp.example.com");
        }
        return v.toLowerCase();
    }

    /** Optional organisational unit for the computer account, as a DN ({@code OU=Servers,DC=corp,DC=example}) or a path ({@code Servers/Files}). */
    public static String ou(String value) {
        String v = StringUtils.trimToNull(value);
        if (v != null && !OU.matcher(v).matches()) {
            throw new IllegalArgumentException("The organisational unit is not valid (at most 255 characters, no quotes, backslash or shell characters)");
        }
        return v;
    }

    /** The join account: {@code name}, {@code name@realm} or {@code DOMAIN\name}. */
    public static String username(String value) {
        String v = StringUtils.trimToEmpty(value);
        if (v.isEmpty() || v.length() > 104 || ACCOUNT_BAD.matcher(v).find()) {
            throw new IllegalArgumentException("The user name is not valid: use name, name@domain or DOMAIN\\name (at most 104 characters)");
        }
        return v;
    }

    /** Checks the password and returns it unchanged. Never shown in an error. */
    public static String password(String value) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("The password is required");
        }
        if (value.length() > 255 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("The password is not valid (at most 255 characters, no line breaks)");
        }
        return value;
    }

    /** Optional group that gets full control on every new share root: {@code Group} or {@code DOMAIN\Group}. */
    public static String adminGroup(String value) {
        String v = StringUtils.trimToNull(value);
        if (v != null && !GROUP.matcher(v).matches()) {
            throw new IllegalArgumentException("The file share admins group is not valid: use Group or DOMAIN\\Group (at most 128 characters)");
        }
        return v;
    }

    /** The domain controller addresses of a server (its DNS servers); a join and a test need at least one. */
    public static List<String> controllers(List<String> dnsServers) {
        if (dnsServers == null || dnsServers.isEmpty()) {
            throw new IllegalArgumentException("Set the addresses of your domain controllers first (updateFileServer dnsservers=, 1 to " + MAX_DCS + ")");
        }
        if (dnsServers.size() > MAX_DCS) {
            throw new IllegalArgumentException("At most " + MAX_DCS + " domain controllers can be used");
        }
        return dnsServers;
    }
}
