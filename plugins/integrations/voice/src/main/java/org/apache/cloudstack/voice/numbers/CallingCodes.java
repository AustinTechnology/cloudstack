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

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The built-in table that turns an E.164 number into the country (ISO code) it belongs to, for the PSTN forwarding whitelist (D16,
 * {@code voice.selfservice.pstn.countries}). Calling code 1 is shared by the US and Canada, and a number there matches a whitelist that names
 * either. The table is deliberately a list of the commonly dialled countries: a code that is not in it is "not recognised", which a customer's
 * whitelist can never allow (an admin is not restricted).
 */
public final class CallingCodes {
    private static final Map<String, Set<String>> BY_CODE = new HashMap<>();

    static {
        String table = "1=US|CA 7=RU|KZ 20=EG 27=ZA 30=GR 31=NL 32=BE 33=FR 34=ES 36=HU 39=IT 40=RO 41=CH 43=AT 44=GB 45=DK 46=SE 47=NO 48=PL 49=DE "
                + "51=PE 52=MX 53=CU 54=AR 55=BR 56=CL 57=CO 58=VE 60=MY 61=AU 62=ID 63=PH 64=NZ 65=SG 66=TH 81=JP 82=KR 84=VN 86=CN 90=TR 91=IN 92=PK "
                + "93=AF 94=LK 95=MM 98=IR 212=MA 213=DZ 216=TN 218=LY 220=GM 233=GH 234=NG 249=SD 251=ET 254=KE 255=TZ 256=UG 260=ZM 263=ZW 351=PT "
                + "352=LU 353=IE 354=IS 355=AL 356=MT 357=CY 358=FI 359=BG 370=LT 371=LV 372=EE 380=UA 381=RS 385=HR 386=SI 420=CZ 421=SK 675=PG 676=TO "
                + "679=FJ 685=WS 687=NC 689=PF 852=HK 853=MO 855=KH 856=LA 880=BD 886=TW 960=MV 961=LB 962=JO 963=SY 964=IQ 965=KW 966=SA 971=AE "
                + "972=IL 973=BH 974=QA 975=BT 976=MN 977=NP 992=TJ 993=TM 994=AZ 995=GE 996=KG 998=UZ";
        for (String e : table.split(" ")) {
            String[] kv = e.split("=");
            BY_CODE.put(kv[0], new LinkedHashSet<>(Arrays.asList(kv[1].split("\\|"))));
        }
    }

    private CallingCodes() {
    }

    /** The countries (ISO codes) of an E.164 number by its longest matching calling code, or an empty set when the code is not in the table. */
    public static Set<String> countriesOf(String e164) {
        if (e164 != null) {
            for (int len = 3; len >= 1; len--) {
                if (e164.length() > len) {
                    Set<String> c = BY_CODE.get(e164.substring(0, len));
                    if (c != null) {
                        return c;
                    }
                }
            }
        }
        return Collections.emptySet();
    }

    /** A comma-separated whitelist ({@code AU,NZ}) as an upper-case set; blank gives the empty set. */
    public static Set<String> parseList(String csv) {
        Set<String> out = new LinkedHashSet<>();
        if (csv != null) {
            for (String s : csv.split(",")) {
                if (!s.trim().isEmpty()) {
                    out.add(s.trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    /** Australian premium (19xx) and satellite (014x) numbers: refused for everyone, administrators included. */
    public static boolean isPremiumOrSatelliteAu(String e164) {
        if (e164 == null || !e164.startsWith("61") || e164.length() < 4) {
            return false;
        }
        String national = e164.substring(2);
        return national.startsWith("19") || national.startsWith("14");
    }
}
