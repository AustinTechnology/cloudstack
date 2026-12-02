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
package org.apache.cloudstack.licensing.spi;

import java.time.LocalDate;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The neutral default used while the windows lane is not installed: the CloudStack guest OS only (DESIGN 4.2 steps 3 to 5). The two generic adoption
 * types prove nothing about the real OS and map to {@code unknown}, so they are checked before the category.
 */
public final class DefaultOsClassProvider implements OsClassProvider {
    private static final Pattern DESKTOP = Pattern.compile("(?i)windows\\s+(xp|vista|7|8|8\\.1|10|11)\\b");
    private static final Pattern LINUX = Pattern.compile("(?i)(linux|ubuntu|centos|debian|red\\s?hat|suse|oracle|fedora|rocky|alma|coreos)");

    @Override
    public OsClassification classify(VmFact vm, LocalDate day) {
        return classifyGuestOs(vm.guestOsName(), vm.guestOsCategory());
    }

    /** The guest-OS rule on its own; the windows lane's ladder calls it for its step 3. */
    public static OsClassification classifyGuestOs(String name, String category) {
        if (name == null && category == null) {
            return new OsClassification(OsClassification.UNKNOWN, "guest_os_none");
        }
        String n = name == null ? "" : name.trim();
        if (n.equalsIgnoreCase("Other (64-bit)") || n.equalsIgnoreCase("Other Ubuntu (64-bit)")) {
            return new OsClassification(OsClassification.UNKNOWN, "guest_os_generic");
        }
        String c = category == null ? "" : category.trim().toLowerCase(Locale.ROOT);
        if (c.equals("windows") || n.toLowerCase(Locale.ROOT).startsWith("windows")) {
            return new OsClassification(DESKTOP.matcher(n).find() ? OsClassification.WINDOWS_DESKTOP : OsClassification.WINDOWS_SERVER, "guest_os");
        }
        if (LINUX.matcher(c).find()) {
            return new OsClassification(OsClassification.LINUX, "guest_os");
        }
        return new OsClassification(OsClassification.OTHER, "guest_os");
    }
}
