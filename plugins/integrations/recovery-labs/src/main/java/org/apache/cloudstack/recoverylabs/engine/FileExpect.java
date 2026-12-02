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
package org.apache.cloudstack.recoverylabs.engine;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;

/** Decides whether an extracted file meets the job's {@code expect} rules (DESIGN 7.3). */
public final class FileExpect {
    private FileExpect() {
    }

    /** @return null when the file passes, otherwise why it does not. An unavailable file is the caller's concern, not a failure here. */
    public static String check(FileSpec spec, Artefact a) {
        if (spec.minSize != null) {
            long size = parse(a.meta.get("size"), a.data.length);
            if (size < spec.minSize) {
                return spec.path + " is " + size + " bytes, expected at least " + spec.minSize;
            }
        }
        if (spec.sha256 != null && !spec.sha256.equalsIgnoreCase(String.valueOf(a.meta.getOrDefault("sha256", a.sha256)))) {
            return spec.path + " has a different sha256 than expected";
        }
        if (spec.regex != null) {
            try {
                String text = new String(a.data, StandardCharsets.UTF_8);
                if (!Pattern.compile(spec.regex).matcher(text).find()) {
                    return spec.path + " does not match the expected pattern";
                }
            } catch (PatternSyntaxException e) {
                return spec.path + ": the expected pattern is not a valid regex";
            }
        }
        return null;
    }

    private static long parse(String s, long dflt) {
        try {
            return s == null ? dflt : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return dflt;
        }
    }
}
