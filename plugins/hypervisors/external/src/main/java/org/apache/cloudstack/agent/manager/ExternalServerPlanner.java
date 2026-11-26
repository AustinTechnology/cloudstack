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
package org.apache.cloudstack.agent.manager;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.extension.Extension;
import org.apache.cloudstack.extension.ExtensionHelper;
import org.apache.cloudstack.extension.ExtensionResourceMap;
import org.apache.cloudstack.framework.extensions.dao.ExtensionDao;
import org.apache.cloudstack.framework.extensions.dao.ExtensionResourceMapDao;
import org.apache.cloudstack.framework.extensions.vo.ExtensionVO;
import org.apache.commons.collections.CollectionUtils;

import com.cloud.dc.DataCenter;
import com.cloud.dc.Pod;
import com.cloud.dc.dao.ClusterDao;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.dc.dao.HostPodDao;
import com.cloud.deploy.DeployDestination;
import com.cloud.deploy.DeploymentPlan;
import com.cloud.deploy.DeploymentPlanner;
import com.cloud.exception.InsufficientServerCapacityException;
import com.cloud.host.Host;
import com.cloud.host.HostVO;
import com.cloud.host.dao.HostDao;
import com.cloud.hypervisor.Hypervisor.HypervisorType;
import com.cloud.offering.ServiceOffering;
import com.cloud.org.Cluster;
import com.cloud.resource.ResourceManager;
import com.cloud.template.VirtualMachineTemplate;
import com.cloud.utils.component.AdapterBase;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.VirtualMachineProfile;

public class ExternalServerPlanner extends AdapterBase implements DeploymentPlanner {

    @Inject
    protected DataCenterDao dcDao;
    @Inject
    protected HostPodDao podDao;
    @Inject
    protected ClusterDao clusterDao;
    @Inject
    protected HostDao hostDao;
    @Inject
    protected ResourceManager resourceMgr;
    @Inject
    ExtensionDao extensionDao;
    @Inject
    ExtensionResourceMapDao extensionResourceMapDao;
    @Inject
    ExtensionHelper extensionHelper;

    /**
     * An ISO belongs to no extension. An instance created from one can go to any cluster whose extension is
     * enabled, ready and says it can create an instance from an ISO.
     */
    protected List<Long> isoClusterIds(List<Long> clusterIds) {
        return clusterIds.stream().filter(clusterId -> {
            Long id = extensionHelper.getExtensionIdForCluster(clusterId);
            ExtensionVO extension = id == null ? null : extensionDao.findById(id);
            return extension != null && Extension.State.Enabled.equals(extension.getState()) && extension.isPathReady()
                    && extensionHelper.isInstanceIsoSupported(id);
        }).collect(Collectors.toList());
    }

    @Override
    public DeployDestination plan(VirtualMachineProfile vmProfile, DeploymentPlan plan, ExcludeList avoid) throws InsufficientServerCapacityException {
        VirtualMachine vm = vmProfile.getVirtualMachine();
        ServiceOffering offering = vmProfile.getServiceOffering();
        VirtualMachineTemplate template = vmProfile.getTemplate();
        Long extensionId = template.getExtensionId();
        final boolean fromIso = extensionId == null && com.cloud.storage.Storage.ImageFormat.ISO == template.getFormat();
        final ExtensionVO extensionVO = fromIso ? null : extensionDao.findById(extensionId);
        if (fromIso) {
            logger.debug("External instance {} is created from an ISO; its cluster's extension is used", vmProfile.getInstanceName());
        } else if (extensionVO == null) {
            logger.error("Extension associated with {} cannot be found during deployment of external instance {}",
                    template, vmProfile.getInstanceName());
            return null;
        }
        if (!fromIso && !Extension.State.Enabled.equals(extensionVO.getState())) {
            logger.error("{} is not in enabled state therefore planning can not be done for deployment of external instance {}",
                    extensionVO, vmProfile.getInstanceName());
            return null;
        }
        if (!fromIso && !extensionVO.isPathReady()) {
            logger.error("{} path is not in ready state therefore planning can not be done for deployment of external instance {}",
                    extensionVO, vmProfile.getInstanceName());
            return null;
        }

        String haVmTag = (String)vmProfile.getParameter(VirtualMachineProfile.Param.HaTag);

        // The avoid set carries what the deployment manager excluded: dedicated pods, clusters and hosts the
        // owner may not use, explicit dedication, disabled resources and hosts already tried. Honour it as the
        // other planners do.
        Long lastHostClusterId = null;
        if (vm.getLastHostId() != null) {
            HostVO h = hostDao.findById(vm.getLastHostId());
            if (h != null && !avoid.shouldAvoid(h)) {
                DataCenter dc = dcDao.findById(h.getDataCenterId());
                Pod pod = podDao.findById(h.getPodId());
                Cluster c = clusterDao.findById(h.getClusterId());
                logger.debug("Start external {} on last used {}", vm, h);
                return new DeployDestination(dc, pod, c, h);
            }
            if (h != null) {
                // The instance exists in the external system behind its last host's cluster, so it can only
                // move to another host of that cluster.
                lastHostClusterId = h.getClusterId();
                logger.debug("Last used {} of external {} is in the avoid set; looking at the other hosts of its cluster", h, vm);
            }
        }

        String hostTag = null;
        if (haVmTag != null) {
            hostTag = haVmTag;
        } else if (offering.getHostTag() != null) {
            String[] tags = offering.getHostTag().split(",");
            if (tags.length > 0) {
                hostTag = tags[0];
            }
        }

        List<Long> clusterIds = clusterDao.listEnabledClusterIdsByZoneHypervisorArch(vm.getDataCenterId(),
                HypervisorType.External, vmProfile.getTemplate().getArch());
        List<Long> extensionClusterIds = fromIso ? isoClusterIds(clusterIds)
                : extensionResourceMapDao.listResourceIdsByExtensionIdAndType(extensionId, ExtensionResourceMap.ResourceType.Cluster);
        if (CollectionUtils.isEmpty(extensionClusterIds)) {
            logger.error("No clusters associated with {} to plan deployment of external instance {}",
                    vmProfile.getInstanceName());
            return null;
        }
        clusterIds = clusterIds.stream()
                .filter(extensionClusterIds::contains)
                .collect(Collectors.toList());
        // As every planner: a destination named in the plan (a host, cluster or pod chosen at deployment) bounds the search.
        if (plan.getClusterId() != null) {
            clusterIds.retainAll(List.of(plan.getClusterId()));
        } else if (plan.getPodId() != null) {
            clusterIds.removeIf(clusterId -> !plan.getPodId().equals(clusterDao.findById(clusterId).getPodId()));
        }
        if (lastHostClusterId != null) {
            clusterIds.retainAll(List.of(lastHostClusterId));
        }
        logger.debug("Found {} clusters associated with {}", clusterIds.size(), fromIso ? "extensions that create from an ISO" : extensionVO);
        HostVO target = null;
        List<HostVO> hosts;
        for (Long clusterId : clusterIds) {
            hosts = resourceMgr.listAllUpAndEnabledHosts(Host.Type.Routing, clusterId, null,
                    vm.getDataCenterId());
            hosts.removeIf(host -> avoid.shouldAvoid(host));
            if (plan.getHostId() != null) {
                hosts.removeIf(host -> host.getId() != plan.getHostId());
            }
            if (hostTag != null) {
                for (HostVO host : hosts) {
                    hostDao.loadHostTags(host);
                    List<String> hostTags = host.getHostTags();
                    if (hostTags.contains(hostTag)) {
                        target = host;
                        break;
                    }
                }
            } else {
                if (CollectionUtils.isNotEmpty(hosts)) {
                    Collections.shuffle(hosts);
                    target = hosts.get(0);
                    break;
                }
            }
        }

        if (target != null) {
            DataCenter dc = dcDao.findById(target.getDataCenterId());
            Pod pod = podDao.findById(target.getPodId());
            Cluster cluster = clusterDao.findById(target.getClusterId());
            return new DeployDestination(dc, pod, cluster, target);
        }

        logger.warn("Cannot find suitable host for deploying external instance {}", vmProfile.getInstanceName());
        return null;
    }

    @Override
    public boolean canHandle(VirtualMachineProfile vm, DeploymentPlan plan, ExcludeList avoid) {
        return vm.getHypervisorType() == HypervisorType.External;
    }

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        return true;
    }

    @Override
    public boolean start() {
        return true;
    }

    @Override
    public boolean stop() {
        return true;
    }

}
