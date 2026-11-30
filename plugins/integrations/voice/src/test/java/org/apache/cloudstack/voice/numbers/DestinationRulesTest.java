package org.apache.cloudstack.voice.numbers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.spi.Destination;
import org.junit.Test;

/** D16 and rule E for destinations, the calling-code table, DID kinds and the destination JSON. */
public class DestinationRulesTest {

    private static DestinationRules.Context customer() {
        DestinationRules.Context c = new DestinationRules.Context();
        c.admin = false;
        c.allowedCountries = new HashSet<>(Arrays.asList("AU"));
        c.ownTrunk = t -> t.equals("76778");
        c.ownDialplan = t -> t.equals("6002");
        c.ownCallflow = t -> t.equals("5236");
        return c;
    }

    private static DestinationRules.Context admin() {
        DestinationRules.Context c = new DestinationRules.Context();
        c.admin = true;
        return c;
    }

    private static List<Destination> one(Destination.Type t, String target) {
        return Collections.singletonList(new Destination(t, target));
    }

    private static void refused(List<Destination> l, DestinationRules.Context c, String fragment) {
        try {
            DestinationRules.validate(l, c);
            fail("expected a refusal containing '" + fragment + "'");
        } catch (ServerApiException e) {
            assertTrue(e.getDescription(), e.getDescription().contains(fragment));
        }
    }

    @Test
    public void aCustomerRoutesToTheirOwnTrunkDialplanAndCallFlowOnly() {
        DestinationRules.validate(one(Destination.Type.TRUNK, "76778"), customer());
        DestinationRules.validate(one(Destination.Type.DIALPLAN, "6002"), customer());
        DestinationRules.validate(one(Destination.Type.CALLFLOW, "5236"), customer());
        refused(one(Destination.Type.TRUNK, "99999"), customer(), "does not belong to this domain");
        refused(one(Destination.Type.DIALPLAN, "7000"), customer(), "does not belong to this domain");
        refused(one(Destination.Type.CALLFLOW, "1"), customer(), "does not belong to this domain");
    }

    @Test
    public void portalDestinationFormatsReadBackFromTheCarrierAreAccepted() {
        for (String f : new String[] {"E164", "0NSN", "+E164", "8 Digit", "SIP Trunk ID", "+0NSN"}) {
            Destination d = new Destination(Destination.Type.PSTN, "61412345678");
            d.destinationFormat = f;
            DestinationRules.validate(Collections.singletonList(d), admin());
        }
        for (String f : new String[] {"", "E164;drop", "+", "8  Digit", " E164", "E164 ", "a+b"}) {
            Destination d = new Destination(Destination.Type.PSTN, "61412345678");
            d.destinationFormat = f;
            refused(Collections.singletonList(d), admin(), "format is malformed");
        }
    }

    @Test
    public void freeFormSipUrisAreAdminOnly() {
        refused(one(Destination.Type.SIP_URI, "100@203.0.113.5"), customer(), "only be set by an administrator");
        DestinationRules.validate(one(Destination.Type.SIP_URI, "100@203.0.113.5"), admin());
        DestinationRules.validate(one(Destination.Type.SIP_URI, "${destination_number}@pbx.example.com"), admin());
        refused(one(Destination.Type.SIP_URI, "not a uri"), admin(), "SIP URI");
    }

    @Test
    public void pstnIsRestrictedToWhitelistedCountriesAndRefusesPremiumAndSatelliteForEveryone() {
        DestinationRules.validate(one(Destination.Type.PSTN, "61412345678"), customer());
        refused(one(Destination.Type.PSTN, "6421123456"), customer(), "NZ");
        refused(one(Destination.Type.PSTN, "447911123456"), customer(), "GB");
        refused(one(Destination.Type.PSTN, "999123456789"), customer(), "this country");
        DestinationRules.Context nz = customer();
        nz.allowedCountries = new HashSet<>(Arrays.asList("AU", "NZ"));
        DestinationRules.validate(one(Destination.Type.PSTN, "6421123456"), nz);
        // an administrator is not bound by the whitelist, but premium and satellite stay refused
        DestinationRules.validate(one(Destination.Type.PSTN, "447911123456"), admin());
        refused(one(Destination.Type.PSTN, "611900123456"), admin(), "premium");
        refused(one(Destination.Type.PSTN, "611900123456"), customer(), "premium");
        refused(one(Destination.Type.PSTN, "61147123456"), admin(), "satellite");
        refused(one(Destination.Type.PSTN, "0412345678"), admin(), "E.164");
        refused(one(Destination.Type.PSTN, "+61412345678"), admin(), "E.164");
    }

    @Test
    public void aDisabledClassIsRefusedForACustomerOnly() {
        DestinationRules.Context c = customer();
        c.allowedClasses = new HashSet<>(Arrays.asList("trunk", "hangup"));
        DestinationRules.validate(one(Destination.Type.HANGUP, "16"), c);
        refused(one(Destination.Type.PSTN, "61412345678"), c, "pstn destinations are not enabled");
        refused(one(Destination.Type.VOICEMAIL, "a@example.com"), c, "voicemail destinations are not enabled");
        DestinationRules.Context a = admin();
        a.allowedClasses = c.allowedClasses;
        DestinationRules.validate(one(Destination.Type.PSTN, "61412345678"), a);
    }

    @Test
    public void shapesAndTimingAreChecked() {
        refused(Collections.<Destination>emptyList(), admin(), "At least one");
        refused(one(Destination.Type.HANGUP, "200"), admin(), "between 1 and 127");
        refused(one(Destination.Type.FAX, ""), admin(), "needs an e-mail");
        refused(one(Destination.Type.VOICEMAIL, "nope"), admin(), "e-mail");
        DestinationRules.validate(one(Destination.Type.VOICEMAIL, ""), admin());
        Destination d = new Destination(Destination.Type.TRUNK, "76778");
        d.failoverSeconds = 2;
        refused(Collections.singletonList(d), admin(), "failover time");
        d.failoverSeconds = 180;
        DestinationRules.validate(Collections.singletonList(d), admin());
        d.progressTimeout = 0;
        refused(Collections.singletonList(d), admin(), "progress timeout");
        d.progressTimeout = 3;
        d.continueOnFail = Arrays.asList("17", "x");
        refused(Collections.singletonList(d), admin(), "Q.850");
        d.continueOnFail = Arrays.asList("17", "21");
        d.cidHeader = "pid; drop table";
        refused(Collections.singletonList(d), admin(), "malformed");
    }

    @Test
    public void aListHasAtMostTenDestinations() {
        Destination[] many = new Destination[11];
        for (int i = 0; i < many.length; i++) {
            many[i] = new Destination(Destination.Type.TRUNK, "76778");
        }
        refused(Arrays.asList(many), admin(), "at most 10");
        DestinationRules.validate(Arrays.asList(Arrays.copyOf(many, 10)), admin());
    }

    @Test
    public void callingCodesMapToCountriesByTheLongestPrefix() {
        assertEquals(new HashSet<>(Arrays.asList("AU")), CallingCodes.countriesOf("61412345678"));
        assertEquals(new HashSet<>(Arrays.asList("NZ")), CallingCodes.countriesOf("6421123456"));
        assertEquals(new HashSet<>(Arrays.asList("HK")), CallingCodes.countriesOf("85291234567"));
        assertTrue(CallingCodes.countriesOf("12125551234").contains("US"));
        assertTrue(CallingCodes.countriesOf("12125551234").contains("CA"));
        assertTrue(CallingCodes.countriesOf("999").isEmpty());
        Set<String> list = CallingCodes.parseList(" au, nz ,,");
        assertEquals(new HashSet<>(Arrays.asList("AU", "NZ")), list);
        assertTrue(CallingCodes.parseList(null).isEmpty());
        assertFalse(CallingCodes.isPremiumOrSatelliteAu("61412345678"));
        assertFalse(CallingCodes.isPremiumOrSatelliteAu("611300123456"));
    }

    @Test
    public void didKindsAndRangeSizesFollowThePricingTypes() {
        assertEquals("geographic", DidKinds.of("61862884915").kind);
        assertEquals(1, DidKinds.of("61862884915").rangeSize);
        assertEquals(10, DidKinds.of("6186170507#").rangeSize);
        assertEquals(100, DidKinds.of("618617050#").rangeSize);
        assertEquals("1300", DidKinds.of("611300123456").kind);
        assertEquals("1800", DidKinds.of("611800123456").kind);
        assertEquals("13", DidKinds.of("61131234").kind);
        assertEquals("mobile", DidKinds.of("61412345678").kind);
        assertEquals("other", DidKinds.of("6490001234").kind);
    }

    @Test
    public void destinationJsonRoundTripsTheEditorShape() {
        Destination d = new Destination(Destination.Type.PSTN, "61412345678");
        d.failoverSeconds = 120;
        d.continueOnFail = Arrays.asList("17");
        String json = NumbersJson.toJson(Arrays.asList(d, new Destination(Destination.Type.VOICEMAIL, "a@example.com")));
        List<Destination> back = NumbersJson.parse(json);
        assertEquals(2, back.size());
        assertEquals(Destination.Type.PSTN, back.get(0).type);
        assertEquals(Integer.valueOf(120), back.get(0).failoverSeconds);
        assertEquals(Arrays.asList("17"), back.get(0).continueOnFail);
        assertEquals("a@example.com", back.get(1).target);
        assertEquals("pstn:61412345678, voicemail:a@example.com", NumbersJson.summary(back));
        assertTrue(NumbersJson.parse("").isEmpty());
        try {
            NumbersJson.parse("{not json");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("JSON"));
        }
        // unknown fields from a newer UI are ignored, not fatal
        assertEquals(1, NumbersJson.parse("[{\"type\":\"HANGUP\",\"target\":\"16\",\"extra\":1}]").size());
    }
}
