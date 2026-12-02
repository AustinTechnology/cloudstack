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
package org.apache.cloudstack.recoverylabs.reports;

/**
 * What is written to Halo (DESIGN 8.3). Every text says "Austin Cloud", never "CloudStack". A note names the report by id and hash, so the evidence chain
 * can be checked from the ticket.
 */
public final class HaloText {
    static final String PRODUCT = ReportRenderer.PRODUCT;

    private HaloText() {
    }

    public static String dedupe(String jobUuid, String period) {
        return "recoverylabs:" + jobUuid + ":" + period;
    }

    public static String ticketSummary(String job, String period, boolean monthly) {
        return monthly ? PRODUCT + " monthly backup verification report: " + job + " (" + period + ")"
                : PRODUCT + " backup verification failed: " + job + " (" + period + ")";
    }

    public static String ticketDetails(String customer, String job, String period, boolean monthly) {
        return monthly ? PRODUCT + " backup verification for " + customer + ", job " + job + ": the monthly report for " + period + " is attached as a private note."
                : PRODUCT + " backup verification for " + customer + " failed for job " + job + ". This ticket collects the failed verification runs of " + period + ".";
    }

    private static String where(ReportRow r) {
        return "Report " + r.uuid + " (SHA-256 " + r.sha256 + ") is under Recovery Labs, Reports in the " + PRODUCT + " portal.";
    }

    /** The note for one run report: a failed run, or a run that passed after a failure earlier in the month. */
    public static String runNote(ReportRow r, String job, boolean verifiedAgain) {
        String runPart = "Run " + (r.runUuid == null ? "" : r.runUuid.substring(0, Math.min(8, r.runUuid.length()))) + " of job " + job + " ended "
                + ReportRenderer.time(r.generated) + ": ";
        return runPart + (verifiedAgain ? "verified again. " : "") + r.summary + ". " + where(r);
    }

    public static String monthlyNote(ReportRow r, String customer, String job) {
        return PRODUCT + " monthly backup verification report " + r.period + " for " + customer + " (job " + job + "): " + r.summary + ". " + where(r);
    }
}
