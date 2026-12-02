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

/** The outcome of classifying one VM: its OS class, the rule that matched, and an optional exemption the rule implies. */
public final class OsClassification {
    public static final String WINDOWS_SERVER = "windows_server";
    public static final String WINDOWS_DESKTOP = "windows_desktop";
    public static final String LINUX = "linux";
    public static final String OTHER = "other";
    public static final String UNKNOWN = "unknown";

    private final String osClass;
    private final String source;
    private final String exemptReason;

    public OsClassification(String osClass, String source) {
        this(osClass, source, null);
    }

    /** @param exemptReason when not null the VM's OS-class-scoped products count for it but report and bill as 0 (for example the legacy halo.billing.spla=false). */
    public OsClassification(String osClass, String source, String exemptReason) {
        this.osClass = osClass;
        this.source = source;
        this.exemptReason = exemptReason;
    }

    public String osClass() {
        return osClass;
    }

    public String source() {
        return source;
    }

    public String exemptReason() {
        return exemptReason;
    }
}
