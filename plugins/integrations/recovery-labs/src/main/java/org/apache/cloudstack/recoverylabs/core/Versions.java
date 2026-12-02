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
package org.apache.cloudstack.recoverylabs.core;

/** Version comparisons for {@code testRecoveryLabSource}. */
public final class Versions {
    private Versions() {
    }

    /** True when a build such as {@code 13.1.2.57} is at least {@code major.minor}. An unreadable version is not accepted. */
    public static boolean atLeast(String build, int major, int minor) {
        if (build == null) {
            return false;
        }
        String[] parts = build.trim().split("\\.");
        try {
            int ma = Integer.parseInt(parts[0]);
            int mi = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            return ma > major || (ma == major && mi >= minor);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** The extension id in a plug-in path such as {@code /extension/<id>/api/v1}. */
    public static String pluginIdOf(String path) {
        String[] seg = path.split("/");
        for (int i = 0; i < seg.length - 1; i++) {
            if ("extension".equals(seg[i])) {
                return seg[i + 1];
            }
        }
        return null;
    }
}
