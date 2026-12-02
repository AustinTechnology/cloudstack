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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesConfig;
import org.apache.commons.lang3.StringUtils;

/**
 * Validation of what a customer may put into a share (DESIGN 5). The name becomes a directory under {@code /srv/shares}, an SMB section name
 * and a UNC path, so it is deliberately narrower than what Windows allows: letters, digits, dot, dash and underscore. Each check throws an
 * {@link IllegalArgumentException} whose message is shown to the caller.
 */
public final class ShareRules {
    public static final String PATH_ROOT = "/srv/shares/";
    public static final int MAX_SHARES_PER_SERVER = 200;
    public static final long MIN_QUOTA_BYTES = 1L << 20;
    public static final int MAX_PRINCIPALS_PER_LIST = 50;

    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$");
    private static final Set<String> RESERVED = Set.of("global", "homes", "printers", "print", "ipc", "admin", "c", "con", "prn", "aux", "nul", "com1", "com2", "com3",
            "com4", "com5", "com6", "com7", "com8", "com9", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");
    private static final Pattern SID = Pattern.compile("^S-1-\\d{1,3}(-\\d{1,12}){1,14}$");
    private static final Pattern PRINCIPAL = Pattern.compile("^([\\p{L}\\p{N}._-]{1,63}\\\\)?[\\p{L}\\p{N}][\\p{L}\\p{N} ._()$@-]{0,127}$");

    private ShareRules() {
    }

    public static String name(String name) {
        if (name == null || !NAME.matcher(name).matches() || name.endsWith(".")) {
            throw new IllegalArgumentException("The share name must be 1 to 80 letters, digits, dots, dashes or underscores, starting with a letter or digit and not ending with a dot");
        }
        String base = name.toLowerCase(Locale.ROOT);
        int dot = base.indexOf('.');
        if (RESERVED.contains(dot < 0 ? base : base.substring(0, dot))) {
            throw new IllegalArgumentException("The share name " + name + " is reserved");
        }
        return name;
    }

    public static String path(String name) {
        return PATH_ROOT + name;
    }

    public static String description(String description) {
        if (description == null) {
            return null;
        }
        String d = description.trim();
        if (d.length() > 255) {
            throw new IllegalArgumentException("The description is limited to 255 characters");
        }
        for (int i = 0; i < d.length(); i++) {
            if (Character.isISOControl(d.charAt(i))) {
                throw new IllegalArgumentException("The description must not contain control characters");
            }
        }
        return d;
    }

    /**
     * A quota must be at least 1 MiB and, when the size of the data disk is known, no larger than it. When {@code usedBytes} is known it must
     * not be below the current use, because the filesystem would then refuse every write to the share.
     */
    public static void quota(Long quotaBytes, Long capacityBytes, Long usedBytes) {
        if (quotaBytes == null) {
            return;
        }
        if (quotaBytes < MIN_QUOTA_BYTES) {
            throw new IllegalArgumentException("The quota must be at least 1 MiB (quotabytes=0 on update removes it)");
        }
        if (capacityBytes != null && capacityBytes > 0 && quotaBytes > capacityBytes) {
            throw new IllegalArgumentException("The quota is larger than the data disk of the file server (" + capacityBytes + " bytes)");
        }
        if (usedBytes != null && quotaBytes < usedBytes) {
            throw new IllegalArgumentException("The quota is below the " + usedBytes + " bytes the share already uses");
        }
    }

    /** Reads one comma separated list of AD groups or users; duplicates inside the list are dropped. */
    public static List<String> principals(String label, String csv) {
        Set<String> out = new LinkedHashSet<>();
        for (String p : FileSharesConfig.parseList(csv)) {
            if (!SID.matcher(p).matches() && !PRINCIPAL.matcher(p).matches()) {
                throw new IllegalArgumentException("Not a valid group or user in " + label + ": " + StringUtils.abbreviate(p, 60));
            }
            out.add(p);
        }
        if (out.size() > MAX_PRINCIPALS_PER_LIST) {
            throw new IllegalArgumentException(label + " takes at most " + MAX_PRINCIPALS_PER_LIST + " entries");
        }
        return new ArrayList<>(out);
    }

    /** A name may appear in only one of the three lists, or it is unclear which right it gets. */
    public static void disjoint(Acl acl) {
        Set<String> seen = new LinkedHashSet<>();
        for (List<String> l : List.of(acl.fullControl, acl.change, acl.read)) {
            for (String p : l) {
                if (!seen.add(p.toLowerCase(Locale.ROOT))) {
                    throw new IllegalArgumentException(p + " is in more than one of fullcontrol, change and read");
                }
            }
        }
    }
}
