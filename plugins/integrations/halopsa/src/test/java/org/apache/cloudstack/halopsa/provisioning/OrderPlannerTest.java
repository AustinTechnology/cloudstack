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
package org.apache.cloudstack.halopsa.provisioning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.apache.cloudstack.halopsa.provisioning.ProvTestSupport.Rig;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.plan.ApprovalRule;
import org.apache.cloudstack.halopsa.provisioning.plan.LineParams;
import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlan;
import org.apache.cloudstack.halopsa.provisioning.plan.Overrides;
import org.apache.cloudstack.halopsa.provisioning.plan.PlanResult;
import org.apache.cloudstack.halopsa.provisioning.plan.PlanStep;
import org.apache.cloudstack.halopsa.provisioning.plan.QuoteView;
import org.apache.cloudstack.halopsa.provisioning.plan.SoView;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

public class OrderPlannerTest {

    private static PlanResult plan(Rig r, JsonNode so) {
        return r.engine.planFor(SoView.parse(so), new Overrides());
    }

    private static int count(OrderPlan p, String step) {
        int n = 0;
        for (PlanStep s : p.steps) {
            if (s.step.equals(step)) {
                n++;
            }
        }
        return n;
    }

    @Test
    public void lineParametersParseQuotedAndUnquotedPairs() {
        Map<String, String> p = LineParams.parse("Cloud server name=web, template=\"Ubuntu 24.04\"; disk=100:premium", "ip=10.0.0.5 NAME=override");
        assertEquals("override", p.get("name"));
        assertEquals("Ubuntu 24.04", p.get("template"));
        assertEquals("100:premium", p.get("disk"));
        assertEquals("10.0.0.5", p.get("ip"));
        assertEquals("premium", LineParams.disk("100:premium")[1]);
        try {
            LineParams.disk("lots");
            throw new AssertionError("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("disk must be"));
        }
    }

    @Test
    public void approvalRuleChecksQuoteAndOrderAndTheirLink() {
        ApprovalRule rule = ApprovalRule.parse("quote.approvalstate=2 AND so.status IN (0, 4)");
        SoView so = SoView.parse(ProvTestSupport.so(100, 3149, 4, 50, 1));
        assertNull(rule.explain(so, QuoteView.parse(ProvTestSupport.quote(50, 3149, 100, 2))));
        assertTrue(rule.explain(so, QuoteView.parse(ProvTestSupport.quote(50, 3149, 100, 1))).contains("quote.approvalstate is 1"));
        assertTrue(rule.explain(so, QuoteView.parse(ProvTestSupport.quote(50, 3149, 999, 2))).contains("does not link back"));
        assertTrue(rule.explain(so, null).contains("no linked quote"));
        assertTrue(rule.explain(SoView.parse(ProvTestSupport.so(100, 3149, 8, 50, 1)), QuoteView.parse(ProvTestSupport.quote(50, 3149, 100, 2))).contains("so.status is 8"));
        try {
            ApprovalRule.parse("so.colour=3");
            throw new AssertionError("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Cannot read") || expected.getMessage().contains("Unknown"));
        }
    }

    @Test
    public void mappedClientGetsDeployStepsIntoItsOwnAccountAndTheComponentLinesAreCompared() {
        Rig r = new Rig();
        r.standardOrder();
        PlanResult res = plan(r, r.halo.orders.get(100L));
        assertTrue(res.needsInput.toString(), res.isDeployable());
        OrderPlan p = res.plan;
        assertFalse(p.client.newClient);
        assertEquals("acme", p.client.accountName);
        assertEquals(2, count(p, DeployJob.DEPLOY_VM));
        assertEquals(2, count(p, DeployJob.ENSURE_ASSET));
        assertEquals(0, count(p, DeployJob.CREATE_DOMAIN));
        assertEquals(1, count(p, DeployJob.TICKET_NOTE));
        PlanStep vm1 = p.steps.stream().filter(s -> s.naturalKey.equals("so:100:line:1:vm:1")).findFirst().get();
        assertEquals("web-1", vm1.params.get("name"));
        assertEquals("T1", vm1.params.get("templateUuid"));
        assertEquals("D1", vm1.params.get("diskOfferingUuid"));
        assertEquals(100, ((Number) vm1.params.get("diskGb")).intValue());
        assertEquals("net-acme-lan", vm1.params.get("networkUuid"));
        // two VMs of 2 vCPU = 4 vCPU matches line 2; the switch line is only listed
        assertTrue(p.warnings.toString(), p.warnings.isEmpty());
        assertEquals(3, res.lines.size());
        assertEquals("billing_only", res.lines.get(1).state);
        assertEquals("unmapped", res.lines.get(2).state);
    }

    @Test
    public void componentMismatchWarnsButDoesNotBlock() {
        Rig r = new Rig();
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 2, "Cloud server", "name=web template=Ubuntu"), ProvTestSupport.line(2, 565, 6, "vCPU", "")));
        PlanResult res = plan(r, r.halo.orders.get(100L));
        assertTrue(res.isDeployable());
        assertTrue(res.plan.warnings.toString(), res.plan.warnings.get(0).contains("bills 6 vCPU but the plan deploys 4"));
    }

    @Test
    public void missingNameTemplateAndNetworkAreAskedFor() {
        Rig r = new Rig();
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 1, "Cloud server", "")));
        PlanResult res = plan(r, r.halo.orders.get(100L));
        assertFalse(res.isDeployable());
        assertEquals("lines.1.name", res.needsInput.get(0).field);
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 1, "Cloud server", "name=web")));
        assertEquals("lines.1.template", plan(r, r.halo.orders.get(100L)).needsInput.get(0).field);
        // a customer with two networks must say which
        r.cloud.addNetwork(31, "acme-dmz", 20);
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 1, "Cloud server", "name=web template=Ubuntu")));
        assertEquals("lines.1.network", plan(r, r.halo.orders.get(100L)).needsInput.get(0).field);
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 1, "Cloud server", "name=web template=Ubuntu network=acme-dmz")));
        assertTrue(plan(r, r.halo.orders.get(100L)).isDeployable());
    }

    @Test
    public void overridesFillGapsAndBeatTheLineText() {
        Rig r = new Rig();
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 1, "Cloud server", "name=web template=Ubuntu")));
        Overrides ov = Overrides.fromJson("{\"lines\":{\"1\":{\"name\":\"db01\"}}}");
        PlanResult res = r.engine.planFor(SoView.parse(r.halo.orders.get(100L)), ov);
        assertEquals("db01", res.plan.steps.stream().filter(s -> s.step.equals(DeployJob.DEPLOY_VM)).findFirst().get().params.get("name"));
        assertEquals("{\"lines\":{\"1\":{\"name\":\"db01\"}}}", ov.toJson());
    }

    @Test
    public void quantityBecomesNumberedVmsAndBadQuantitiesAreAsked() {
        Rig r = new Rig();
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 3, "Cloud server", "name=app template=Ubuntu")));
        PlanResult res = plan(r, r.halo.orders.get(100L));
        assertEquals(3, count(res.plan, DeployJob.DEPLOY_VM));
        assertEquals("app-3", res.plan.steps.stream().filter(s -> s.naturalKey.equals("so:100:line:1:vm:3")).findFirst().get().params.get("name"));
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 1.5, "Cloud server", "name=app template=Ubuntu")));
        assertEquals("lines.1.quantity", plan(r, r.halo.orders.get(100L)).needsInput.get(0).field);
        r.settings.maxPerLine = 2;
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 3, "Cloud server", "name=app template=Ubuntu")));
        assertTrue(plan(r, r.halo.orders.get(100L)).plan.problems.get(0).contains("limit is 2"));
    }

    @Test
    public void unmappedClientPlansDomainAccountAndMappingFirst() {
        Rig r = new Rig();
        r.settings.headroom = 50;
        r.halo.orders.put(101L, ProvTestSupport.so(101, 5000, 0, 51, 1, ProvTestSupport.line(1, 901, 1, "Network", "name=lan"),
                ProvTestSupport.line(2, 900, 2, "Cloud server", "name=web template=Ubuntu")));
        PlanResult res = plan(r, r.halo.orders.get(101L));
        assertTrue(res.needsInput.toString(), res.isDeployable());
        OrderPlan p = res.plan;
        assertTrue(p.client.newClient);
        assertEquals("BrandNewPtyLtd", p.client.domainName);
        assertEquals("BrandNewPtyLtd", p.client.accountName);
        assertEquals(DeployJob.CREATE_DOMAIN, p.steps.get(0).step);
        assertEquals(DeployJob.CREATE_ACCOUNT, p.steps.get(1).step);
        assertEquals(DeployJob.CREATE_MAPPING, p.steps.get(2).step);
        assertEquals(DeployJob.SET_LIMITS, p.steps.get(3).step);
        assertEquals(DeployJob.CREATE_NETWORK, p.steps.get(4).step);
        // limits: 2 VMs, 4 vCPU, 8192 MB, each plus 50%
        assertEquals(3, ((Number) p.steps.get(3).params.get("instances")).intValue());
        assertEquals(6, ((Number) p.steps.get(3).params.get("cpu")).intValue());
        // the VMs use the network the order creates
        PlanStep vm = p.steps.stream().filter(s -> s.step.equals(DeployJob.DEPLOY_VM)).findFirst().get();
        assertEquals("so:101:line:1:net:1", vm.params.get("networkFromKey"));
        assertNotNull(p.fingerprint());
    }

    @Test
    public void aDomainOfAnotherClientIsNeverReused() {
        Rig r = new Rig();
        r.halo.clients.put(5000L, "Acme");
        r.halo.orders.put(101L, ProvTestSupport.so(101, 5000, 0, 51, 1, ProvTestSupport.line(1, 901, 1, "Network", "name=lan")));
        PlanResult res = plan(r, r.halo.orders.get(101L));
        assertEquals("domainname", res.needsInput.get(0).field);
        assertTrue(res.needsInput.get(0).reason.contains("mapped to Halo client 3149"));
        // an unmapped domain of that name is reused with a warning
        r.mappings.rows.clear();
        r.cloud.addDomain(11, "BrandNew");
        r.halo.clients.put(5000L, "Brand New");
        res = plan(r, r.halo.orders.get(101L));
        assertTrue(res.needsInput.toString(), res.isDeployable());
        assertFalse(res.plan.client.newDomain);
        assertTrue(res.plan.warnings.get(0).contains("already exists and is unmapped"));
    }

    @Test
    public void validationProblemsBlockThePlan() {
        Rig r = new Rig();
        r.standardOrder();
        r.cloud.problems.put("vm:web-2", java.util.Collections.singletonList("a VM named web-2 already exists in the account"));
        r.cloud.problems.put("headroom", java.util.Collections.singletonList("account acme has 19 of 20 instances used; the order needs 2 more"));
        PlanResult res = plan(r, r.halo.orders.get(100L));
        assertFalse(res.isDeployable());
        assertEquals(2, res.plan.problems.size());
        CatalogItem c = new CatalogItem();
        c.kind = CatalogItem.VPC;
        assertFalse(c.isAutomated());
    }
}
