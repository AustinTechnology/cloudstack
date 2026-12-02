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
package org.apache.cloudstack.halopsa.billing.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.Kind;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.State;

/**
 * Matches the clients' computed quantities with the Halo recurring-invoice lines (DESIGN sections 7.3 to 7.5). Pure: the caller supplies the
 * Halo snapshot and the claims. It decides for every client and SKU what the preview shows; it never decides to write something unclaimed.
 */
public final class LinePlanner {
    private static final BigDecimal ADJUSTMENT_FLOOR = new BigDecimal("0.005");
    /** An invoice that generates within this time of the run is treated as already gone (Q12). */
    static final Duration GENERATION_MARGIN = Duration.ofHours(1);

    private LinePlanner() {
    }

    /** Everything the planner needs from outside the usage data. */
    public static class Input {
        private Instant now;
        private List<ClientSkuQty> quantities = new ArrayList<>();
        private List<Claim> claims = new ArrayList<>();
        private Map<Long, List<RiSnapshot>> invoicesByClient = new HashMap<>();
        private Map<Long, BigDecimal> lastWrittenByClaim = new HashMap<>();
        private Map<Long, Sku> skusById = new HashMap<>();
        private Map<Long, String> clientNames = new HashMap<>();
        private List<ExternalQty> externals = new ArrayList<>();
        private Map<Long, BigDecimal> lastWrittenPriceByClaim = new HashMap<>();

        /** Proposals of external sources for {@code EXTERNAL/PRICED} SKUs (quantity, unit price, description, or blocked). */
        public Input externals(List<ExternalQty> v) {
            this.externals = v;
            return this;
        }

        /** Unit price the plugin last wrote for a claim of a PRICED SKU, keyed by claim id. */
        public Input lastWrittenPriceByClaim(Map<Long, BigDecimal> v) {
            this.lastWrittenPriceByClaim = v;
            return this;
        }

        List<Claim> claims() {
            return claims;
        }

        Map<Long, String> clientNames() {
            return clientNames;
        }

        public Input now(Instant v) {
            this.now = v;
            return this;
        }

        public Input quantities(List<ClientSkuQty> v) {
            this.quantities = v;
            return this;
        }

        public Input claims(List<Claim> v) {
            this.claims = v;
            return this;
        }

        public Input invoicesByClient(Map<Long, List<RiSnapshot>> v) {
            this.invoicesByClient = v;
            return this;
        }

        /** Quantity the plugin last wrote for a claim (from the last applied line), keyed by claim id. */
        public Input lastWrittenByClaim(Map<Long, BigDecimal> v) {
            this.lastWrittenByClaim = v;
            return this;
        }

        public Input skusById(Map<Long, Sku> v) {
            this.skusById = v;
            return this;
        }

        public Input clientNames(Map<Long, String> v) {
            this.clientNames = v;
            return this;
        }

        public int invoicesByClientSize() {
            int n = 0;
            for (List<RiSnapshot> l : invoicesByClient.values()) {
                n += l.size();
            }
            return n;
        }
    }

    public static List<PlannedLine> plan(Input in) {
        List<PlannedLine> out = new ArrayList<>();
        Map<String, ClientSkuQty> byKey = new LinkedHashMap<>();
        for (ClientSkuQty q : in.quantities) {
            byKey.put(q.getHaloClientId() + ":" + q.getSku().getId(), q);
        }
        Map<String, ExternalQty> ext = new LinkedHashMap<>();
        for (ExternalQty e : in.externals) {
            ext.put(e.getHaloClientId() + ":" + e.getSku().getId(), e);
        }
        Set<String> handled = new HashSet<>();
        // claimed lines first: also clients that now have no usage get an explicit zero
        for (Claim c : in.claims) {
            Sku sku = in.skusById.get(c.getSkuMapId());
            if (sku == null || !sku.isEnabled()) {
                continue;
            }
            String k = c.getHaloClientId() + ":" + sku.getId();
            if (sku.getModel() == Sku.Model.PRICED) {
                handled.add(k);
                out.add(claimedPriced(in, c, sku, ext.get(k)));
                continue;
            }
            if (sku.isExternal()) {
                handled.add(k);
                out.add(claimedExternalQuantity(in, c, sku, ext.get(k)));
                continue;
            }
            ClientSkuQty q = byKey.get(k);
            BigDecimal proposed = q == null ? Meters.round(sku, BigDecimal.ZERO) : q.getProposedQty();
            BigDecimal raw = q == null ? BigDecimal.ZERO : q.getRawQty();
            String name = q != null ? q.getHaloClientName() : in.clientNames.get(c.getHaloClientId());
            handled.add(k);
            out.add(claimed(in, c, sku, name, raw, proposed, q == null));
            if (q != null && sku.getModel() == Sku.Model.SUBSCRIPTION) {
                adjustment(in, q, c.getRecurringInvoiceId(), c.getLineId(), c.getId(), out);
            }
        }
        for (ClientSkuQty q : in.quantities) {
            String k = q.getHaloClientId() + ":" + q.getSku().getId();
            if (handled.contains(k)) {
                continue;
            }
            unclaimed(in, q, out);
        }
        for (Map.Entry<String, ExternalQty> e : ext.entrySet()) {
            if (!handled.contains(e.getKey())) {
                if (e.getValue().isQuantityOnly()) {
                    unclaimedExternalQuantity(in, e.getValue(), out);
                } else {
                    unclaimedPriced(in, e.getValue(), out);
                }
            }
        }
        return out;
    }

    private static PlannedLine pricedBase(ExternalQty e, long clientId, String name, Sku sku) {
        PlannedLine p = new PlannedLine().setHaloClientId(clientId).setHaloClientName(name).setItemId(sku.getHaloItemId()).setSkuMapId(sku.getId()).setKind(Kind.PRICED)
                .setSourceKey(e == null ? null : e.getSourceKey()).setSnapshotKey(e == null ? null : e.getSnapshotKey());
        if (e != null) {
            p.setDomainIds(e.getDomainIds());
        }
        if (e == null || !e.isBlocked()) {
            BigDecimal q = e == null ? BigDecimal.ZERO : e.getQty();
            p.setRawQty(q).setProposedQty(q).setProposedPrice(e == null ? BigDecimal.ZERO : e.getUnitPrice()).setDescription(e == null ? "no charges this period" : e.getDescription());
        }
        return p;
    }

    /** The planned line of a quantity-only external proposal: a QUANTITY line carrying the source and snapshot, so apply can freeze it. Price and description stay Halo's. */
    private static PlannedLine quantityBase(ExternalQty e, long clientId, String name, Sku sku) {
        PlannedLine p = new PlannedLine().setHaloClientId(clientId).setHaloClientName(name).setItemId(sku.getHaloItemId()).setSkuMapId(sku.getId()).setKind(Kind.QUANTITY)
                .setSourceKey(e == null ? null : e.getSourceKey()).setSnapshotKey(e == null ? null : e.getSnapshotKey());
        if (e != null) {
            p.setDomainIds(e.getDomainIds());
        }
        if (e != null && !e.isBlocked()) {
            p.setRawQty(e.getQty()).setProposedQty(e.getQty());
        }
        return p;
    }

    /**
     * A claimed EXTERNAL/subscription line: the source's quantity only. The conflict rule is on quantity (what the plugin last wrote); the unit price
     * and description are never proposed, compared or written. Without a proposal the line is blocked, never set to 0.
     */
    private static PlannedLine claimedExternalQuantity(Input in, Claim c, Sku sku, ExternalQty e) {
        String name = e != null ? e.getHaloClientName() : in.clientNames.get(c.getHaloClientId());
        PlannedLine p = quantityBase(e, c.getHaloClientId(), name, sku).setClaimId(c.getId()).setRecurringInvoiceId(c.getRecurringInvoiceId()).setLineId(c.getLineId());
        RiSnapshot ri = invoice(in, c.getHaloClientId(), c.getRecurringInvoiceId());
        RiSnapshot.Line line = ri == null ? null : ri.line(c.getLineId());
        if (ri == null || line == null || ri.isDisabled()) {
            return p.setState(State.MISSING_LINE).setNote(ri == null ? "the claimed recurring invoice was not found for this client" : ri.isDisabled()
                    ? "the claimed recurring invoice is disabled" : "the claimed line is no longer on the recurring invoice");
        }
        p.setHaloQty(line.getQty()).setUnitPrice(line.getUnitPrice()).setItemDecimals(line.getDecimals()).setRiNextCreation(ri.getNextCreation());
        BigDecimal last = in.lastWrittenByClaim.get(c.getId());
        p.setLastWrittenQty(last);
        if (e == null) {
            return p.setState(State.BLOCKED).setNote("blocked, not written: the source gave no proposal for this line");
        }
        if (e.isBlocked()) {
            return p.setState(State.BLOCKED).setNote(blockedNote(e));
        }
        StringBuilder note = new StringBuilder();
        decimalsNote(sku, line, e.getQty(), note);
        if (last != null && last.compareTo(line.getQty()) != 0) {
            return p.setState(State.CONFLICT).setNote(note + "Halo quantity " + plain(line.getQty()) + " is not the " + plain(last) + " this plugin last wrote: edited in Halo, not overwritten");
        }
        if (e.getQty().compareTo(line.getQty()) == 0) {
            return p.setState(State.NO_CHANGE).setNote(note.toString().trim());
        }
        if (isLate(in.now, ri)) {
            return p.setState(State.LATE).setNote(note + lateReason(in.now, ri));
        }
        return p.setState(State.PLANNED).setNote(note.toString().trim());
    }

    /** A quantity-only proposal for a client with no claimed line: candidate lines on its recurring invoices, or a blocked or missing-line row. */
    private static void unclaimedExternalQuantity(Input in, ExternalQty e, List<PlannedLine> out) {
        Sku sku = e.getSku();
        if (e.isBlocked()) {
            out.add(quantityBase(e, e.getHaloClientId(), e.getHaloClientName(), sku).setState(State.BLOCKED).setNote(blockedNote(e)));
            return;
        }
        List<PlannedLine> cands = new ArrayList<>();
        for (RiSnapshot ri : in.invoicesByClient.getOrDefault(e.getHaloClientId(), new ArrayList<>())) {
            if (!ri.isLive(in.now)) {
                continue;
            }
            for (RiSnapshot.Line l : ri.getLines()) {
                if (l.getItemId() == sku.getHaloItemId() && !l.isInactive()) {
                    cands.add(quantityBase(e, e.getHaloClientId(), e.getHaloClientName(), sku).setRecurringInvoiceId(ri.getId()).setLineId(l.getId()).setHaloQty(l.getQty())
                            .setUnitPrice(l.getUnitPrice()).setItemDecimals(l.getDecimals()).setRiNextCreation(ri.getNextCreation()).setState(State.UNCLAIMED));
                }
            }
        }
        if (cands.isEmpty()) {
            if (e.getQty().signum() > 0) {
                out.add(quantityBase(e, e.getHaloClientId(), e.getHaloClientName(), sku).setState(State.MISSING_LINE)
                        .setNote("no recurring-invoice line for item " + sku.getHaloItemId() + ": a person adds the line in Halo, then it is claimed"));
            }
            return;
        }
        for (PlannedLine p : cands) {
            out.add(p.setNote(cands.size() > 1 ? cands.size() + " candidate lines for this item: claim the right one" : "candidate line, not claimed"));
        }
    }

    private static String blockedNote(ExternalQty e) {
        return "blocked, not written: " + String.join("; ", e.getBlockedReasons());
    }

    /** A claimed PRICED line: the source's quantity and price, with the conflict rule extended to the price (Halo edits are never overwritten). */
    private static PlannedLine claimedPriced(Input in, Claim c, Sku sku, ExternalQty e) {
        String name = e != null ? e.getHaloClientName() : in.clientNames.get(c.getHaloClientId());
        PlannedLine p = pricedBase(e, c.getHaloClientId(), name, sku).setClaimId(c.getId()).setRecurringInvoiceId(c.getRecurringInvoiceId()).setLineId(c.getLineId());
        RiSnapshot ri = invoice(in, c.getHaloClientId(), c.getRecurringInvoiceId());
        RiSnapshot.Line line = ri == null ? null : ri.line(c.getLineId());
        if (ri == null || line == null || ri.isDisabled()) {
            return p.setState(State.MISSING_LINE).setNote(ri == null ? "the claimed recurring invoice was not found for this client" : ri.isDisabled()
                    ? "the claimed recurring invoice is disabled" : "the claimed line is no longer on the recurring invoice");
        }
        p.setHaloQty(line.getQty()).setUnitPrice(line.getUnitPrice()).setItemDecimals(line.getDecimals()).setRiNextCreation(ri.getNextCreation());
        BigDecimal lastQty = in.lastWrittenByClaim.get(c.getId());
        BigDecimal lastPrice = in.lastWrittenPriceByClaim.get(c.getId());
        p.setLastWrittenQty(lastQty).setLastWrittenPrice(lastPrice);
        if (e != null && e.isBlocked()) {
            return p.setState(State.BLOCKED).setNote(blockedNote(e));
        }
        if (lastQty != null && lastQty.compareTo(line.getQty()) != 0) {
            return p.setState(State.CONFLICT).setNote("Halo quantity " + plain(line.getQty()) + " is not the " + plain(lastQty) + " this plugin last wrote: edited in Halo, not overwritten");
        }
        if (lastPrice != null && lastPrice.compareTo(line.getUnitPrice()) != 0) {
            return p.setState(State.CONFLICT).setNote("Halo unit price " + plain(line.getUnitPrice()) + " is not the " + plain(lastPrice) + " this plugin last wrote: edited in Halo, not overwritten");
        }
        if (p.getProposedQty().compareTo(line.getQty()) == 0 && p.getProposedPrice().compareTo(line.getUnitPrice()) == 0) {
            return p.setState(State.NO_CHANGE);
        }
        if (isLate(in.now, ri)) {
            return p.setState(State.LATE).setNote(lateReason(in.now, ri));
        }
        return p.setState(State.PLANNED);
    }

    /** A PRICED proposal for a client with no claimed line: candidate lines on its recurring invoices, or a blocked or missing-line row. */
    private static void unclaimedPriced(Input in, ExternalQty e, List<PlannedLine> out) {
        Sku sku = e.getSku();
        if (e.isBlocked()) {
            out.add(pricedBase(e, e.getHaloClientId(), e.getHaloClientName(), sku).setState(State.BLOCKED).setNote(blockedNote(e)));
            return;
        }
        List<PlannedLine> cands = new ArrayList<>();
        for (RiSnapshot ri : in.invoicesByClient.getOrDefault(e.getHaloClientId(), new ArrayList<>())) {
            if (!ri.isLive(in.now)) {
                continue;
            }
            for (RiSnapshot.Line l : ri.getLines()) {
                if (l.getItemId() == sku.getHaloItemId() && !l.isInactive()) {
                    cands.add(pricedBase(e, e.getHaloClientId(), e.getHaloClientName(), sku).setRecurringInvoiceId(ri.getId()).setLineId(l.getId()).setHaloQty(l.getQty())
                            .setUnitPrice(l.getUnitPrice()).setItemDecimals(l.getDecimals()).setRiNextCreation(ri.getNextCreation()).setState(State.UNCLAIMED));
                }
            }
        }
        if (cands.isEmpty()) {
            if (e.getQty().signum() > 0 || e.getUnitPrice().signum() > 0) {
                out.add(pricedBase(e, e.getHaloClientId(), e.getHaloClientName(), sku).setState(State.MISSING_LINE)
                        .setNote("no recurring-invoice line for item " + sku.getHaloItemId() + ": a person adds the priced line in Halo, then it is claimed"));
            }
            return;
        }
        for (PlannedLine p : cands) {
            out.add(p.setNote(cands.size() > 1 ? cands.size() + " candidate lines for this item: claim the right one" : "candidate line, not claimed"));
        }
    }

    private static PlannedLine base(ClientSkuQty q, Sku sku, long clientId, String name, BigDecimal raw, BigDecimal proposed) {
        return new PlannedLine().setHaloClientId(clientId).setHaloClientName(name).setItemId(sku.getHaloItemId()).setSkuMapId(sku.getId())
                .setKind(sku.getModel() == Sku.Model.METERED ? Kind.METERED : Kind.QUANTITY).setRawQty(raw).setProposedQty(proposed);
    }

    private static RiSnapshot invoice(Input in, long clientId, long riId) {
        for (RiSnapshot r : in.invoicesByClient.getOrDefault(clientId, new ArrayList<>())) {
            if (r.getId() == riId) {
                return r;
            }
        }
        return null;
    }

    private static PlannedLine claimed(Input in, Claim c, Sku sku, String name, BigDecimal raw, BigDecimal proposed, boolean noUsage) {
        PlannedLine p = base(null, sku, c.getHaloClientId(), name, raw, proposed).setClaimId(c.getId()).setRecurringInvoiceId(c.getRecurringInvoiceId()).setLineId(c.getLineId());
        RiSnapshot ri = invoice(in, c.getHaloClientId(), c.getRecurringInvoiceId());
        RiSnapshot.Line line = ri == null ? null : ri.line(c.getLineId());
        if (ri == null || line == null || ri.isDisabled()) {
            return p.setState(State.MISSING_LINE).setNote(ri == null ? "the claimed recurring invoice was not found for this client" : ri.isDisabled()
                    ? "the claimed recurring invoice is disabled" : "the claimed line is no longer on the recurring invoice");
        }
        p.setHaloQty(line.getQty()).setUnitPrice(line.getUnitPrice()).setItemDecimals(line.getDecimals()).setRiNextCreation(ri.getNextCreation());
        BigDecimal last = in.lastWrittenByClaim.get(c.getId());
        p.setLastWrittenQty(last);
        StringBuilder note = new StringBuilder();
        if (noUsage && line.getQty().signum() > 0) {
            note.append("the client has no CloudStack quantity in this period; the line is set to 0 and never deleted. ");
        }
        decimalsNote(sku, line, proposed, note);
        if (last != null && last.compareTo(line.getQty()) != 0) {
            return p.setState(State.CONFLICT).setNote(note + "Halo quantity " + plain(line.getQty()) + " is not the " + plain(last) + " this plugin last wrote: edited in Halo, not overwritten");
        }
        if (proposed.compareTo(line.getQty()) == 0) {
            return p.setState(State.NO_CHANGE).setNote(note.toString().trim());
        }
        if (isLate(in.now, ri)) {
            return p.setState(State.LATE).setNote(note + lateReason(in.now, ri));
        }
        return p.setState(State.PLANNED).setNote(note.toString().trim());
    }

    private static boolean isLate(Instant now, RiSnapshot ri) {
        return (ri.getNextCreation() != null && ri.getNextCreation().isBefore(now.plus(GENERATION_MARGIN))) || Boolean.TRUE.equals(ri.getLatestInvoiceSent());
    }

    private static String lateReason(Instant now, RiSnapshot ri) {
        return Boolean.TRUE.equals(ri.getLatestInvoiceSent()) ? "the latest invoice of this recurring invoice was already sent" : "the recurring invoice generates at " + ri.getNextCreation()
                + " UTC, before this quantity can be applied";
    }

    private static void decimalsNote(Sku sku, RiSnapshot.Line line, BigDecimal proposed, StringBuilder note) {
        if (proposed.stripTrailingZeros().scale() > line.getDecimals()) {
            note.append("the line keeps ").append(line.getDecimals()).append(" decimal places, so Halo may round ").append(plain(proposed)).append(". ");
        }
    }

    private static void unclaimed(Input in, ClientSkuQty q, List<PlannedLine> out) {
        Sku sku = q.getSku();
        boolean any = false;
        List<PlannedLine> cands = new ArrayList<>();
        for (RiSnapshot ri : in.invoicesByClient.getOrDefault(q.getHaloClientId(), new ArrayList<>())) {
            if (!ri.isLive(in.now) || (!q.getPinnedInvoices().isEmpty() && !q.getPinnedInvoices().contains(ri.getId()))) {
                continue;
            }
            for (RiSnapshot.Line l : ri.getLines()) {
                if (l.getItemId() == sku.getHaloItemId() && !l.isInactive()) {
                    any = true;
                    PlannedLine p = base(q, sku, q.getHaloClientId(), q.getHaloClientName(), q.getRawQty(), q.getProposedQty()).setRecurringInvoiceId(ri.getId()).setLineId(l.getId())
                            .setHaloQty(l.getQty()).setUnitPrice(l.getUnitPrice()).setItemDecimals(l.getDecimals()).setRiNextCreation(ri.getNextCreation()).setState(State.UNCLAIMED);
                    cands.add(p);
                }
            }
        }
        if (!any) {
            if (q.getProposedQty().signum() > 0) {
                out.add(base(q, sku, q.getHaloClientId(), q.getHaloClientName(), q.getRawQty(), q.getProposedQty()).setState(State.MISSING_LINE)
                        .setNote("no recurring-invoice line for item " + sku.getHaloItemId() + ": a person adds the priced line in Halo, then it is claimed"));
            }
            return;
        }
        for (PlannedLine p : cands) {
            p.setNote(cands.size() > 1 ? cands.size() + " candidate lines for this item: claim the right one" : "candidate line, not claimed");
            out.add(p);
            if (sku.getModel() == Sku.Model.SUBSCRIPTION && cands.size() == 1) {
                adjustmentFor(q, p.getRecurringInvoiceId(), p.getLineId(), null, p.getHaloQty(), out);
            }
        }
    }

    private static void adjustment(Input in, ClientSkuQty q, long riId, long lineId, long claimId, List<PlannedLine> out) {
        RiSnapshot ri = invoice(in, q.getHaloClientId(), riId);
        RiSnapshot.Line l = ri == null ? null : ri.line(lineId);
        if (l != null) {
            adjustmentFor(q, riId, lineId, claimId, l.getQty(), out);
        }
    }

    /**
     * P4: the closed month's pro-rata difference, the sum over days of (qty that day minus qty billed) / days in the month, which equals the
     * average quantity minus the billed quantity when the Halo quantity was in force all month. Shown, never written.
     */
    private static void adjustmentFor(ClientSkuQty q, long riId, long lineId, Long claimId, BigDecimal billed, List<PlannedLine> out) {
        BigDecimal delta = q.getAverageQty().setScale(2, RoundingMode.HALF_UP).subtract(billed.setScale(2, RoundingMode.HALF_UP));
        if (delta.abs().compareTo(ADJUSTMENT_FLOOR) < 0) {
            return;
        }
        out.add(new PlannedLine().setHaloClientId(q.getHaloClientId()).setHaloClientName(q.getHaloClientName()).setClaimId(claimId).setRecurringInvoiceId(riId).setLineId(lineId)
                .setItemId(q.getSku().getHaloItemId()).setSkuMapId(q.getSku().getId()).setKind(Kind.ADJUSTMENT).setRawQty(q.getAverageQty()).setHaloQty(billed).setProposedQty(delta)
                .setState(State.MANUAL).setNote("quantity-months to charge (+) or credit (-) for the closed period, average " + plain(q.getAverageQty().setScale(2, RoundingMode.HALF_UP))
                        + " against " + plain(billed) + " billed; entered by hand, never written (P4)"));
    }

    static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
