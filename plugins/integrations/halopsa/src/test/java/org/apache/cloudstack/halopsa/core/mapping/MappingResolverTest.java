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
package org.apache.cloudstack.halopsa.core.mapping;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Test;

/** Validity windows and precedence of the dated customer mapping (DESIGN section 2.1). */
public class MappingResolverTest {
    private static final Instant NOV29 = Instant.parse("2026-11-29T00:00:00Z");
    private static long ids = 0;

    private static MappingRow domain(long domainId, long client, Instant from, Instant to) {
        return new MappingRow().setId(++ids).setUuid("m" + ids).setScope(Scope.DOMAIN).setDomainId(domainId).setHaloClientId(client).setValidFrom(from).setValidTo(to);
    }

    private static MappingRow vm(String uuid, long client, ServiceClass cls, boolean billable, Instant from) {
        return new MappingRow().setId(++ids).setUuid("m" + ids).setScope(Scope.RESOURCE).setResourceType("VirtualMachine").setResourceUuid(uuid).setHaloClientId(client)
                .setServiceClass(cls).setBillable(billable).setValidFrom(from);
    }

    private static ResourceRef vmRef(String uuid, long domainId) {
        return new ResourceRef("VirtualMachine", uuid, domainId, 1);
    }

    @Test
    public void windowIsHalfOpenAndVoidedRowsNeverMatch() {
        MappingRow r = domain(10, 716, NOV29, Instant.parse("2026-12-10T00:00:00Z"));
        assertFalse(r.isValidAt(NOV29.minusSeconds(1)));
        assertTrue(r.isValidAt(NOV29));
        assertTrue(r.isValidAt(Instant.parse("2026-12-09T23:59:59Z")));
        assertFalse(r.isValidAt(Instant.parse("2026-12-10T00:00:00Z")));
        r.setVoided(true);
        assertFalse(r.isValidAt(NOV29));
        assertFalse(domain(10, 1, NOV29, null).isValidAt(NOV29.minusSeconds(1)));
        assertTrue(domain(10, 1, NOV29, null).isValidAt(Instant.parse("2099-01-01T00:00:00Z")));
    }

    @Test
    public void overlapRulesPerSubject() {
        MappingRow open = domain(10, 716, NOV29, null);
        // same subject, later start while the first is open: overlap
        assertTrue(MappingResolver.findOverlap(Arrays.asList(open), domain(10, 999, Instant.parse("2027-01-01T00:00:00Z"), null)).isPresent());
        // another domain: fine
        assertFalse(MappingResolver.findOverlap(Arrays.asList(open), domain(11, 716, NOV29, null)).isPresent());
        // after the first is ended, a new row can start exactly at the end instant
        MappingRow ended = domain(10, 716, NOV29, Instant.parse("2027-01-01T00:00:00Z"));
        assertFalse(MappingResolver.findOverlap(Arrays.asList(ended), domain(10, 999, Instant.parse("2027-01-01T00:00:00Z"), null)).isPresent());
        assertTrue(MappingResolver.findOverlap(Arrays.asList(ended), domain(10, 999, Instant.parse("2026-12-31T23:59:59Z"), null)).isPresent());
        // a voided row does not block
        MappingRow v = domain(10, 716, NOV29, null);
        v.setVoided(true);
        assertFalse(MappingResolver.findOverlap(Arrays.asList(v), domain(10, 999, NOV29, null)).isPresent());
        // a resource row and a domain row are different subjects
        assertFalse(MappingResolver.findOverlap(Arrays.asList(open), vm("vm1", 12, ServiceClass.INTERNAL, false, NOV29)).isPresent());
    }

    @Test
    public void twoDomainsMayMapToOneClientButOneSubjectToOneClient() {
        List<MappingRow> rows = new ArrayList<>();
        rows.add(domain(10, 716, NOV29, null));   // AcclaimAccounting
        rows.add(domain(11, 716, NOV29, null));   // MuntzAcclaimAccounting
        assertEquals(716, MappingResolver.resolve(rows, vmRef("a", 10), Arrays.asList(10L, 1L), NOV29).get().getHaloClientId());
        assertEquals(716, MappingResolver.resolve(rows, vmRef("b", 11), Arrays.asList(11L, 1L), NOV29).get().getHaloClientId());
        assertTrue(MappingResolver.findOverlap(rows, domain(10, 3151, NOV29, null)).isPresent());
    }

    @Test
    public void precedenceResourceThenProjectThenDomainThenAncestor() {
        MappingRow parent = domain(1, 100, NOV29, null);
        MappingRow child = domain(2, 200, NOV29, null);
        MappingRow project = new MappingRow().setId(++ids).setUuid("p").setScope(Scope.PROJECT).setProjectUuid("proj-1").setHaloClientId(300).setValidFrom(NOV29);
        MappingRow pbx = vm("pbx", 12, ServiceClass.INTERNAL, false, NOV29);
        List<MappingRow> rows = Arrays.asList(parent, child, project, pbx);
        List<Long> chain = Arrays.asList(2L, 1L);
        // resource row wins
        Resolution r = MappingResolver.resolve(rows, vmRef("pbx", 2), chain, NOV29).map(Resolution::new).get();
        assertEquals(12, r.getHaloClientId());
        assertEquals(ServiceClass.INTERNAL, r.getServiceClass());
        assertFalse(r.isBillable());
        // project beats domain
        assertEquals(300, MappingResolver.resolve(rows, new ResourceRef("VirtualMachine", "x", 2, 1, "proj-1"), chain, NOV29).get().getHaloClientId());
        // own domain beats ancestor
        assertEquals(200, MappingResolver.resolve(rows, vmRef("x", 2), chain, NOV29).get().getHaloClientId());
        // nearest ancestor when the own domain has no row
        assertEquals(100, MappingResolver.resolve(rows, vmRef("x", 3), Arrays.asList(3L, 1L), NOV29).get().getHaloClientId());
        // no row anywhere (ROOT, internal domains): unmapped
        assertFalse(MappingResolver.resolve(rows, vmRef("x", 9), Arrays.asList(9L, 8L), NOV29).isPresent());
        // before the first window: unmapped
        assertFalse(MappingResolver.resolve(rows, vmRef("x", 2), chain, NOV29.minusSeconds(1)).isPresent());
    }

    @Test
    public void usageDayAttributionUsesTheRowValidAtMidnightGmt() {
        // ownership changes at 12:00 GMT on 5 Dec: 5 Dec still bills the old client, 6 Dec the new one
        Instant change = Instant.parse("2026-12-05T12:00:00Z");
        List<MappingRow> rows = Arrays.asList(domain(10, 716, NOV29, change), domain(10, 999, change, null));
        List<Optional<Resolution>> days = MappingResolver.resolveDays(rows, vmRef("a", 10), Arrays.asList(10L), LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 7));
        assertEquals(4, days.size());
        assertEquals(716, days.get(0).get().getHaloClientId());
        assertEquals(716, days.get(1).get().getHaloClientId());
        assertEquals(999, days.get(2).get().getHaloClientId());
        assertEquals(999, days.get(3).get().getHaloClientId());
        // a day before the mapping existed is unmapped, never back-filled
        assertFalse(MappingResolver.resolveDays(rows, vmRef("a", 10), Arrays.asList(10L), LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 28)).get(0).isPresent());
    }

    @Test
    public void childDomainNeverInheritsAFurtherAncestorsClientForThePortal() {
        // Lumity (3111) has a row, RetSys (3131) a row of its own: the nearest wins; a child with no row of its own takes the nearest ancestor's row
        MappingRow lumity = domain(1, 3111, NOV29, null);
        MappingRow retsys = domain(2, 3131, NOV29, null);
        List<MappingRow> rows = Arrays.asList(lumity, retsys);
        assertEquals(3131, MappingResolver.nearestDomainRow(rows, Arrays.asList(2L, 1L), NOV29).get().getHaloClientId());
        assertEquals(3111, MappingResolver.nearestDomainRow(rows, Arrays.asList(1L), NOV29).get().getHaloClientId());
    }
}
