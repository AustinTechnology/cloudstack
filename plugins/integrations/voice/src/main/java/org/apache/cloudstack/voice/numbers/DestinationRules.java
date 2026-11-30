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
package org.apache.cloudstack.voice.numbers;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.spi.Destination;

/**
 * Rule E for a destination list (DESIGN 5.1, 8.2): what a caller may route a number or dialplan to. Everything is checked in code, before
 * anything is sent to the carrier.
 * <ul>
 * <li>every caller: the list is 1 to 10 destinations of well-formed values; AU premium (19xx) and satellite (014x) numbers are refused;</li>
 * <li>a customer (Domain Admin): the destination class is in {@code voice.selfservice.destinations}, a trunk, dialplan or call flow belongs to
 * the same domain as the subject, a PSTN number is in a whitelisted country (D16), and free-form SIP URIs are refused;</li>
 * <li>an administrator may route anywhere the shape allows.</li>
 * </ul>
 */
public final class DestinationRules {
    public static final Set<String> ALL_CLASSES = Collections.unmodifiableSet(new LinkedHashSet<>(
            java.util.Arrays.asList("trunk", "dialplan", "callflow", "voicemail", "fax", "hangup", "pstn")));
    static final int MAX_DESTINATIONS = 10;
    private static final Pattern E164 = Pattern.compile("^[1-9][0-9]{7,14}$");
    private static final Pattern DIGITS = Pattern.compile("^[0-9]{1,20}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s,;<>\"]+@[^@\\s,;<>\"]+\\.[^@\\s,;<>\"]+$");
    private static final Pattern SIP_URI = Pattern.compile("^[A-Za-z0-9_.!~*'()%+${}#-]+@[A-Za-z0-9_.:\\[\\]-]+$");
    /** The portal's format values (E164, 0NSN, +E164, 8 Digit, SIP Trunk ID); a leading plus and single inner spaces are tolerated for values not yet listed. */
    static final Set<String> KNOWN_FORMATS = Collections.unmodifiableSet(new LinkedHashSet<>(
            java.util.Arrays.asList("E164", "0NSN", "+E164", "8 Digit", "SIP Trunk ID")));
    private static final Pattern FORMAT = Pattern.compile("^(?=.{1,32}$)\\+?[A-Za-z0-9_-]+( [A-Za-z0-9_-]+)*$");

    private DestinationRules() {
    }

    /** What the caller may do, resolved by the manager from the role and the domain's settings. */
    public static final class Context {
        public boolean admin;
        public Set<String> allowedClasses = ALL_CLASSES;
        public Set<String> allowedCountries = Collections.singleton("AU");
        /** True when the SIP user is a trunk of the subject's domain. */
        public Predicate<String> ownTrunk = t -> false;
        /** True when the dialplan id belongs to the subject's domain. */
        public Predicate<String> ownDialplan = t -> false;
        /** True when the call-flow id belongs to the subject's domain. */
        public Predicate<String> ownCallflow = t -> false;
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    /** The destination class of a type, for {@code voice.selfservice.destinations}; null for a free-form SIP URI, which only an administrator may use. */
    public static String classOf(Destination.Type t) {
        switch (t) {
            case TRUNK:
                return "trunk";
            case PSTN:
                return "pstn";
            case DIALPLAN:
                return "dialplan";
            case CALLFLOW:
                return "callflow";
            case VOICEMAIL:
                return "voicemail";
            case FAX:
                return "fax";
            case HANGUP:
                return "hangup";
            default:
                return null;
        }
    }

    public static void validate(List<Destination> list, Context ctx) {
        if (list == null || list.isEmpty()) {
            throw refuse("At least one destination is required");
        }
        if (list.size() > MAX_DESTINATIONS) {
            throw refuse("A number can have at most " + MAX_DESTINATIONS + " destinations");
        }
        int n = 1;
        for (Destination d : list) {
            validate(d, n++, ctx);
        }
    }

    private static void validate(Destination d, int n, Context ctx) {
        String where = "Destination " + n + ": ";
        if (d == null || d.type == null) {
            throw refuse(where + "the type is missing");
        }
        String t = d.target == null ? "" : d.target.trim();
        d.target = t;
        shape(d, t, where);
        timing(d, where);
        String cls = classOf(d.type);
        if (!ctx.admin) {
            if (cls == null) {
                throw refuse(where + "a free-form SIP URI can only be set by an administrator; choose one of your own trunks");
            }
            if (!ctx.allowedClasses.contains(cls)) {
                throw refuse(where + cls + " destinations are not enabled for your domain");
            }
            ownership(d, t, where, ctx);
        }
        if (d.type == Destination.Type.PSTN) {
            if (CallingCodes.isPremiumOrSatelliteAu(t)) {
                throw refuse(where + "premium (19xx) and satellite (014x) numbers cannot be used as a forwarding destination");
            }
            if (!ctx.admin) {
                Set<String> countries = CallingCodes.countriesOf(t);
                boolean ok = false;
                for (String c : countries) {
                    ok |= ctx.allowedCountries.contains(c);
                }
                if (!ok) {
                    throw refuse(where + "forwarding to " + (countries.isEmpty() ? "this country" : String.join("/", countries))
                            + " is not allowed for your domain (allowed: " + (ctx.allowedCountries.isEmpty() ? "none" : String.join(", ", ctx.allowedCountries)) + ")");
                }
            }
        }
    }

    private static void ownership(Destination d, String t, String where, Context ctx) {
        switch (d.type) {
            case TRUNK:
                if (!ctx.ownTrunk.test(t)) {
                    throw refuse(where + "trunk " + t + " does not belong to this domain");
                }
                break;
            case DIALPLAN:
                if (!ctx.ownDialplan.test(t)) {
                    throw refuse(where + "dialplan " + t + " does not belong to this domain");
                }
                break;
            case CALLFLOW:
                if (!ctx.ownCallflow.test(t)) {
                    throw refuse(where + "call flow " + t + " does not belong to this domain");
                }
                break;
            default:
                break;
        }
    }

    private static void shape(Destination d, String t, String where) {
        switch (d.type) {
            case TRUNK:
            case DIALPLAN:
            case CALLFLOW:
                if (!DIGITS.matcher(t).matches()) {
                    throw refuse(where + "the identifier must be a number");
                }
                break;
            case SIP_URI:
                if (t.length() > 255 || !SIP_URI.matcher(t).matches()) {
                    throw refuse(where + "this must be a SIP URI in the form user@host");
                }
                break;
            case PSTN:
                if (!E164.matcher(t).matches()) {
                    throw refuse(where + "enter the number in E.164 format without a plus, for example 61412345678");
                }
                break;
            case HANGUP:
                if (!t.isEmpty()) {
                    int cause;
                    try {
                        cause = Integer.parseInt(t);
                    } catch (NumberFormatException e) {
                        throw refuse(where + "the hangup cause must be a Q.850 code");
                    }
                    if (cause < 1 || cause > 127) {
                        throw refuse(where + "the hangup cause must be a Q.850 code between 1 and 127");
                    }
                }
                break;
            case VOICEMAIL:
            case FAX:
                if (!t.isEmpty() && (t.length() > 254 || !EMAIL.matcher(t).matches())) {
                    throw refuse(where + "enter a valid e-mail address");
                }
                if (t.isEmpty() && d.type == Destination.Type.FAX) {
                    throw refuse(where + "Fax2Email needs an e-mail address");
                }
                break;
            default:
                break;
        }
    }

    private static void timing(Destination d, String where) {
        if (d.failoverSeconds != null && d.failoverSeconds != -1 && (d.failoverSeconds < 3 || d.failoverSeconds > 180)) {
            throw refuse(where + "failover time must be -1 (fail over if unreachable) or 3 to 180 seconds");
        }
        if (d.progressTimeout < 1 || d.progressTimeout > 60) {
            throw refuse(where + "progress timeout must be 1 to 60 seconds");
        }
        for (String f : new String[] {d.cidFormat, d.destinationFormat, d.cidHeader}) {
            if (f == null || !(KNOWN_FORMATS.contains(f) || FORMAT.matcher(f).matches())) {
                throw refuse(where + "a caller ID or destination format is malformed");
            }
        }
        if (d.sipTransport == null || !("UDP".equalsIgnoreCase(d.sipTransport) || "TCP".equalsIgnoreCase(d.sipTransport))) {
            throw refuse(where + "SIP transport must be UDP or TCP");
        }
        if (d.ruri != null && (d.ruri.length() > 255 || d.ruri.matches(".*[\\s\\p{Cntrl}].*"))) {
            throw refuse(where + "the RURI must not contain spaces or control characters");
        }
        if (d.continueOnFail != null) {
            for (String c : d.continueOnFail) {
                if (c == null || !c.matches("^[0-9]{1,3}$")) {
                    throw refuse(where + "continue-on-fail codes must be Q.850 numbers");
                }
            }
        }
    }
}
