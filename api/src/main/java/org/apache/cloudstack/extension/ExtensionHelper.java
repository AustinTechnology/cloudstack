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

package org.apache.cloudstack.extension;

import java.util.List;
import java.util.Map;

import com.cloud.network.Network.Capability;
import com.cloud.network.Network.Service;

public interface ExtensionHelper {
    Long getExtensionIdForCluster(long clusterId);
    Extension getExtension(long id);
    Extension getExtensionByNameAndType(String name, Extension.Type type);
    Extension getExtensionForCluster(long clusterId);
    List<String> getExtensionReservedResourceDetails(long extensionId);

    /**
     * Name of the extension detail that an Orchestrator extension sets to "true" when its script
     * handles the "scale" action, which changes the CPU count and memory of a stopped instance.
     */
    String INSTANCE_SCALE_SUPPORTED = "instancescalesupported";

    /**
     * Whether the extension declares, with the detail {@link #INSTANCE_SCALE_SUPPORTED}, that it can scale instances.
     */
    boolean isInstanceScaleSupported(long extensionId);

    /** Explicit opt-in for the read-only getconfig instance action. */
    String INSTANCE_GET_CONFIG_SUPPORTED = "instancegetconfigsupported";

    boolean isInstanceGetConfigSupported(long extensionId);

    String INSTANCE_NIC_CHANGE_SUPPORTED = "instancenicchangesupported";

    /** Whether this enabled orchestrator supports plugnic and unplugnic instance operations. */
    boolean isInstanceNicChangeSupported(long extensionId);

    String INSTANCE_NIC_HOTPLUG_SUPPORTED = "instancenichotplugsupported";

    /** Online NIC changes require both the base NIC capability and this separate opt-in. */
    boolean isInstanceNicHotplugSupported(long extensionId);

    String INSTANCE_STORAGE_SUPPORTED = "instancestoragesupported";

    /**
     * Opt-in for the "setpool" instance action: the extension can put an instance into (or take it out of) a
     * provider resource pool, which backup software such as Veeam uses to select the instances a job protects.
     */
    String INSTANCE_POOL_SUPPORTED = "instancepoolsupported";

    boolean isInstancePoolSupported(long extensionId);

    String INSTANCE_GUEST_AGENT_SUPPORTED = "instanceguestagentsupported";

    /**
     * Opt-in for the "guestping", "guestfilewrite" and "guestexec" instance actions: the extension can reach the guest agent of its
     * instances. Managed File Shares uses them as its only control channel to a gateway VM.
     */
    boolean isInstanceGuestAgentSupported(long extensionId);

    /** Whether this enabled orchestrator reports the disks of its instances and can add, grow, delete and move them. */
    boolean isInstanceStorageSupported(long extensionId);

    String INSTANCE_ISO_SUPPORTED = "instanceisosupported";

    /** Whether this enabled orchestrator can change the ISOs in the CD drives of its instances and create an instance from an ISO. */
    boolean isInstanceIsoSupported(long extensionId);

    String INSTANCE_SNAPSHOT_SUPPORTED = "instancesnapshotsupported";

    /** Whether this enabled orchestrator can take, revert to and delete snapshots of its whole instances. */
    boolean isInstanceSnapshotSupported(long extensionId);

    String INSTANCE_VOLUME_SNAPSHOT_SUPPORTED = "instancevolumesnapshotsupported";

    /** Whether this enabled orchestrator can take, revert to, delete and copy out snapshots of one disk of its instances. */
    boolean isInstanceVolumeSnapshotSupported(long extensionId);

    /**
     * Network Guru of Network Extension
     */
    String NETWORK_EXTENSION_GURU_NAME = "NetworkExtensionGuestNetworkGuru";

    /**
     * Extension resource-map detail key holding the isolation method for the physical
     * network (e.g. {@code "NetworkExtension"}).
     * If not specified, the isolation method of physical network will be used.
     */
    String NETWORK_ISOLATION_METHOD_DETAIL_KEY = "network.isolation.method";

    /**
     * Value of {@link #NETWORK_ISOLATION_METHOD_DETAIL_KEY} that indicates
     * the extension owns the network isolation.
     */
    String NETWORK_EXTENSION_ISOLATION_METHOD = "NetworkExtension";

    /**
     * Detail key used to store the comma-separated list of network services provided
     * by a NetworkOrchestrator extension (e.g. {@code "SourceNat,StaticNat,Firewall"}).
     */
    String NETWORK_SERVICES_DETAIL_KEY = "network.services";

    /**
     * Detail key used to store a JSON object mapping each service name to its
     * CloudStack {@link com.cloud.network.Network.Capability} key/value pairs.
     * Example: {@code {"SourceNat":{"SupportedSourceNatTypes":"peraccount"}}}.
     * Used together with {@link #NETWORK_SERVICES_DETAIL_KEY}.
     */
    String NETWORK_SERVICE_CAPABILITIES_DETAIL_KEY = "network.service.capabilities";

    String getExtensionScriptPath(Extension extension);

    /**
     * Finds the extension registered with the given physical network whose name
     * matches the given provider name (case-insensitive).  Returns {@code null}
     * if no matching extension is found.
     *
     * <p>This is the preferred lookup when multiple extensions are registered on
     * the same physical network: the provider name stored in
     * {@code ntwk_service_map} is used to pinpoint the exact extension that
     * handles a given network.</p>
     *
     * @param physicalNetworkId the physical network ID
     * @param providerName      the provider name (must equal the extension name)
     * @return the matching {@link Extension}, or {@code null}
     */
    Extension getExtensionForPhysicalNetworkAndProvider(long physicalNetworkId, String providerName);

    /**
     * Returns ALL {@code extension_resource_map_details} (including hidden) for
     * the specific extension registered on the given physical network.  Used by
     * {@code NetworkExtensionElement} to inject device credentials into the script
     * environment for the correct extension when multiple different extensions are
     * registered on the same physical network.
     *
     * @param physicalNetworkId the physical network ID
     * @param extensionId       the extension ID
     * @return all key/value details including non-display ones, or an empty map
     */
    Map<String, String> getAllResourceMapDetailsForExtensionOnPhysicalNetwork(long physicalNetworkId, long extensionId);

    /**
     * Returns {@code true} if the given provider name is backed by a
     * {@code NetworkOrchestrator} extension registered on any physical network.
     * This is used by {@code NetworkModelImpl} to detect extension-backed providers
     * that are not in the static {@code s_providerToNetworkElementMap}.
     *
     * @param providerName the provider / extension name
     * @return true if the provider is a NetworkExtension provider
     */
    boolean isNetworkExtensionProvider(String providerName);

    /**
     * List all registered extensions filtered by extension {@link Extension.Type}.
     * Useful for callers that need to discover available providers of a given
     * type (e.g. Orchestrator, NetworkOrchestrator).
     *
     * @param type extension type to filter by
     * @return list of matching {@link Extension} instances (empty list if none)
     */
    List<Extension> listExtensionsByType(Extension.Type type);

    /**
     * Returns {@code true} when the extension registered for {@code providerName} on
     * the given physical network has its {@link #NETWORK_ISOLATION_METHOD_DETAIL_KEY}
     * resource-map detail set to {@link #NETWORK_EXTENSION_ISOLATION_METHOD}.
     *
     * @param providerName      provider / extension name
     * @return true if the extension uses NetworkExtension isolation
     */
    boolean usesNetworkExtensionIsolation(String providerName);

    /**
     * Returns the effective {@link Service} → ({@link Capability} → value) capabilities
     * for the given external network provider, looking it up by name on the given
     * physical network.
     *
     * <p>If {@code physicalNetworkId} is {@code null}, the method searches across all
     * physical networks that have extensions registered and returns the capabilities for
     * the first matching extension.</p>
     *
     * @param physicalNetworkId physical network ID, or {@code null} for offering-level queries
     * @param providerName      provider / extension name
     * @return capabilities map, or the default capabilities if no matching extension is found
     */
    Map<Service, Map<Capability, String>> getNetworkCapabilitiesForProvider(Long physicalNetworkId, String providerName);

}
