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
package org.apache.cloudstack.voice.spi;

import java.util.ArrayList;
import java.util.List;

/**
 * One DID or dialplan destination, carrier-neutral (DESIGN 2.1, 8.2). The OTW strings are
 * {@code SIP/<user>@sip.netsip.net.au}, {@code PSTN/<e164>}, {@code DIALPLAN/<id>}, {@code CONDROUTE/<id>}, {@code HANGUP/<cause>},
 * {@code VOICEMAIL} and {@code FAX2EMAIL}.
 */
public class Destination {
    public enum Type { TRUNK, SIP_URI, PSTN, DIALPLAN, CALLFLOW, VOICEMAIL, FAX, HANGUP }

    public Type type;
    /** The trunk SIP user, the SIP URI, the E.164 number, the dialplan or call-flow id, the e-mail address or the Q.850 cause. */
    public String target;
    /** -1 (fail over if unreachable) or 3..180 seconds; null takes the carrier default (PSTN 120, others -1). */
    public Integer failoverSeconds;
    public String cidFormat = "E164";
    public String destinationFormat = "E164";
    public String ruri = "";
    public String cidHeader = "pid";
    public int progressTimeout = 3;
    public String sipTransport = "UDP";
    public List<String> continueOnFail = new ArrayList<>();

    public Destination() {
    }

    public Destination(Type type, String target) {
        this.type = type;
        this.target = target;
    }
}
