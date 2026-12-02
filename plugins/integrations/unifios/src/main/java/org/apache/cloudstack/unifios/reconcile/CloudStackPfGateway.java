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
package org.apache.cloudstack.unifios.reconcile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.core.Sql;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.exception.ResourceUnavailableException;
import com.cloud.network.rules.FirewallRule;
import com.cloud.network.rules.PortForwardingRuleVO;
import com.cloud.network.rules.RulesService;
import com.cloud.network.rules.dao.PortForwardingRulesDao;
import com.cloud.server.ResourceTag;
import com.cloud.server.TaggedResourceService;
import com.cloud.user.AccountService;
import com.cloud.utils.db.Transaction;
import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.utils.net.Ip;

/**
 * The port-forwarding rules on the cluster's ingress IP, through CloudStack's own services (DESIGN 4.3). Rules are owned by the IP's owner, never a
 * customer, and tagged {@code unifios.controller=<uuid>}; the orphan sweep trusts only that tag.
 */
public class CloudStackPfGateway implements PfGateway {
    private static final Logger LOG = LogManager.getLogger(CloudStackPfGateway.class);
    public static final String TAG_CONTROLLER = "unifios.controller";
    public static final String TAG_CLUSTER = "unifios.cluster";

    @Inject
    private PortForwardingRulesDao rulesDao;
    @Inject
    private RulesService rulesService;
    @Inject
    private TaggedResourceService tags;
    @Inject
    private AccountService accountService;

    @Override
    public List<PfRuleView> rulesOn(long ipId) {
        List<PfRuleView> out = new ArrayList<>();
        for (Row r : Db.query(Sql.CS_PF_ON_IP, ipId)) {
            out.add(view(r));
        }
        return out;
    }

    @Override
    public PfRuleView find(long ruleId) {
        Row r = Db.queryOne(Sql.CS_PF_BY_ID, ruleId);
        return r == null ? null : view(r);
    }

    private static PfRuleView view(Row r) {
        PfRuleView v = new PfRuleView();
        v.id = r.lng("id", 0);
        v.uuid = r.str("uuid");
        v.state = r.str("state");
        v.protocol = r.str("protocol");
        v.sourceStart = r.integer("start_port", 0);
        v.sourceEnd = r.integer("end_port", 0);
        v.destIp = r.str("dest_ip_address");
        v.destPort = r.integer("dest_port_start", 0);
        v.vmId = r.lng("instance_id", 0);
        v.controllerTag = r.str("controller_tag");
        return v;
    }

    @Override
    public List<NodeVm> nodeVms(long kubernetesClusterId, long networkId) {
        List<NodeVm> out = new ArrayList<>();
        for (Row r : Db.query(Sql.CS_NODE_VMS, networkId, kubernetesClusterId)) {
            out.add(new NodeVm(r.lng("vm_id", 0), r.str("host_name"), r.str("ip4_address")));
        }
        return out;
    }

    @Override
    public void revoke(long ruleId) {
        if (!rulesService.revokePortForwardingRule(ruleId, false)) {
            throw new CloudRuntimeException("revokePortForwardingRule returned false");
        }
    }

    @Override
    public long add(long ipId, int sourcePort, NodeVm target, int nodePort, long networkId, String controllerUuid, String clusterUuid) {
        Row ip = Db.queryOne(Sql.CS_IP, ipId);
        if (ip == null) {
            throw new CloudRuntimeException("Ingress IP not found");
        }
        final long accountId = ip.lng("account_id", 0);
        final long domainId = ip.lng("domain_id", 0);
        PortForwardingRuleVO rule = Transaction.execute((com.cloud.utils.db.TransactionCallback<PortForwardingRuleVO>) status -> {
            PortForwardingRuleVO r = new PortForwardingRuleVO(null, ipId, sourcePort, sourcePort, new Ip(target.ip), nodePort, nodePort, "udp", networkId,
                    accountId, domainId, target.vmId);
            r.setDisplay(true);
            r.setState(FirewallRule.State.Add);
            return rulesDao.persist(r);
        });
        try {
            Map<String, String> t = new LinkedHashMap<>();
            t.put(TAG_CONTROLLER, controllerUuid);
            t.put(TAG_CLUSTER, clusterUuid);
            tags.createTags(Collections.singletonList(rule.getUuid()), ResourceTag.ResourceObjectType.PortForwardingRule, t, null);
        } catch (RuntimeException e) {
            // The rule is recorded on the controller row too, so it is not lost; an untagged rule is never swept.
            LOG.warn("Could not tag port-forwarding rule {}: {}", rule.getId(), e.getMessage());
        }
        return rule.getId();
    }

    @Override
    public void apply(long ipId) {
        try {
            rulesService.applyPortForwardingRules(ipId, accountService.getSystemAccount());
        } catch (ResourceUnavailableException e) {
            throw new CloudRuntimeException("applyPortForwardingRules: " + e.getClass().getSimpleName(), e);
        }
    }
}
