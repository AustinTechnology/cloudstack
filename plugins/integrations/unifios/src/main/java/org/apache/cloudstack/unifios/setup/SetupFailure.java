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
package org.apache.cloudstack.unifios.setup;

import org.apache.cloudstack.unifios.kube.KubeException;

/**
 * Words for a failed setup. The customer sees a plain reason (never a class name, URL or stack trace) and what to do about it: setup is terminal, so
 * the controller is deleted and created again, and a controller that never finished setup does not quarantine its name.
 */
public final class SetupFailure {
    public static final String EVENT_PREFIX = "Setup failed: ";

    private SetupFailure() {
    }

    /** A short reason in plain words for the exception that stopped the setup job. */
    public static String reason(RuntimeException e) {
        if (e instanceof KubeException) {
            KubeException k = (KubeException) e;
            if (k.isUnreachable()) {
                return "The platform could not reach the console";
            }
            if (k.status() == 401 || k.status() == 403) {
                return "The platform was not allowed to configure the console";
            }
            return "The platform could not configure the console (cluster error " + k.status() + ")";
        }
        if (e instanceof IllegalStateException && e.getMessage() != null && isPlain(e.getMessage())) {
            return e.getMessage();
        }
        return "An unexpected error stopped the setup";
    }

    /** What the customer reads in the list, the details and the wizard. */
    public static String guidance(String reason) {
        String why = reason == null || reason.isBlank() ? "the reason was not recorded" : reason.trim();
        if (why.endsWith(".")) {
            why = why.substring(0, why.length() - 1);
        }
        return "Setup didn't complete: " + why + ". Delete this controller and create it again; its name is free again as soon as the delete finishes.";
    }

    /** The reason held in a SETUP_FAILED history description ("Setup failed: ..."). */
    public static String fromEvent(String description) {
        if (description == null) {
            return null;
        }
        return description.startsWith(EVENT_PREFIX) ? description.substring(EVENT_PREFIX.length()) : description;
    }

    /** Our own messages are sentences; a bare class name or anything with a stack frame or URL is not. */
    private static boolean isPlain(String m) {
        return m.indexOf(' ') > 0 && !m.contains("://") && !m.contains("\n") && !m.contains("Exception") && m.length() <= 200;
    }
}
