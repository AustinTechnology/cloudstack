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
package org.apache.cloudstack.unifios.core;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Every SQL statement of the plugin (DESIGN 1.3, EXPLAIN audit). All values are bound parameters, so each constant can be run under EXPLAIN with
 * literals in place of the question marks. {@link #all()} lists them for the audit.
 */
public final class Sql {
    private static final String C = "`cloud`.";

    // ------------------------------------------------------------------ clusters
    public static final String CLUSTER_BY_ID = "SELECT * FROM " + C + "`uos_cluster` WHERE id = ? AND removed IS NULL";
    public static final String CLUSTER_BY_UUID = "SELECT * FROM " + C + "`uos_cluster` WHERE uuid = ? AND removed IS NULL";
    public static final String CLUSTER_BY_K8S = "SELECT * FROM " + C + "`uos_cluster` WHERE kubernetes_cluster_id = ? AND removed IS NULL";
    public static final String CLUSTER_LIST = "SELECT * FROM " + C + "`uos_cluster` WHERE removed IS NULL ORDER BY id";
    public static final String CLUSTER_INSERT = "INSERT INTO " + C + "`uos_cluster` (uuid, name, kubernetes_cluster_id, api_url, ca_pem, sa_token_enc, network_id, ingress_ip_id, "
            + "pod_cidr, service_cidr, vpc_cidr, node_cidr, stun_port_start, stun_port_end, placement, health, acl_ok, created) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'enabled', 'unknown', 0, UTC_TIMESTAMP())";
    public static final String CLUSTER_UPDATE_TOKEN = "UPDATE " + C + "`uos_cluster` SET api_url = ?, ca_pem = ?, sa_token_enc = ? WHERE id = ?";
    public static final String CLUSTER_UPDATE_CIDRS = "UPDATE " + C + "`uos_cluster` SET pod_cidr = ?, node_cidr = ? WHERE id = ?";
    public static final String CLUSTER_UPDATE_PLACEMENT = "UPDATE " + C + "`uos_cluster` SET placement = ? WHERE id = ?";
    public static final String CLUSTER_UPDATE_NAME = "UPDATE " + C + "`uos_cluster` SET name = ? WHERE id = ?";
    public static final String CLUSTER_UPDATE_RANGE = "UPDATE " + C + "`uos_cluster` SET stun_port_end = ? WHERE id = ?";
    public static final String CLUSTER_UPDATE_HEALTH = "UPDATE " + C + "`uos_cluster` SET health = ?, health_detail = ?, acl_ok = ?, last_reconcile = UTC_TIMESTAMP() WHERE id = ?";
    public static final String CLUSTER_REMOVE = "UPDATE " + C + "`uos_cluster` SET removed = UTC_TIMESTAMP(), sa_token_enc = NULL WHERE id = ?";
    public static final String CLUSTER_LIVE_CONTROLLERS = "SELECT COUNT(*) AS n FROM " + C + "`uos_controller` WHERE cluster_id = ? AND state <> 'purged'";
    public static final String CLUSTER_NODE_COUNTS = "SELECT node_name, COUNT(*) AS n FROM " + C + "`uos_controller` WHERE cluster_id = ? AND node_name IS NOT NULL "
            + "AND state IN ('creating', 'active', 'error') GROUP BY node_name ORDER BY node_name";
    public static final String CLUSTER_PLACEMENT_CANDIDATES = "SELECT * FROM " + C + "`uos_cluster` WHERE removed IS NULL AND placement = 'enabled' ORDER BY id";

    // ------------------------------------------------------------------ STUN ports
    public static final String STUN_SEED = "INSERT IGNORE INTO " + C + "`uos_stun_port` (cluster_id, port, state, updated) VALUES (?, ?, 'free', UTC_TIMESTAMP())";
    public static final String STUN_PICK_FREE = "SELECT id, port FROM " + C + "`uos_stun_port` WHERE cluster_id = ? AND state = 'free' ORDER BY port LIMIT 1 FOR UPDATE";
    public static final String STUN_ALLOCATE = "UPDATE " + C + "`uos_stun_port` SET state = 'allocated', controller_id = ?, updated = UTC_TIMESTAMP() WHERE id = ? AND state = 'free'";
    public static final String STUN_HOLD = "UPDATE " + C + "`uos_stun_port` SET state = 'held', updated = UTC_TIMESTAMP() WHERE controller_id = ?";
    public static final String STUN_UNHOLD = "UPDATE " + C + "`uos_stun_port` SET state = 'allocated', updated = UTC_TIMESTAMP() WHERE controller_id = ?";
    public static final String STUN_FREE = "UPDATE " + C + "`uos_stun_port` SET state = 'free', controller_id = NULL, updated = UTC_TIMESTAMP() WHERE controller_id = ?";
    public static final String STUN_FREE_COUNT = "SELECT COUNT(*) AS n FROM " + C + "`uos_stun_port` WHERE cluster_id = ? AND state = 'free'";

    // ------------------------------------------------------------------ offerings
    public static final String OFFERING_BY_ID = "SELECT * FROM " + C + "`uos_offering` WHERE id = ? AND removed IS NULL";
    public static final String OFFERING_BY_UUID = "SELECT * FROM " + C + "`uos_offering` WHERE uuid = ? AND removed IS NULL";
    public static final String OFFERING_BY_NAME = "SELECT * FROM " + C + "`uos_offering` WHERE name = ? AND removed IS NULL";
    public static final String OFFERING_LIST = "SELECT * FROM " + C + "`uos_offering` WHERE removed IS NULL ORDER BY sort_key, id";
    public static final String OFFERING_INSERT = "INSERT INTO " + C + "`uos_offering` (uuid, name, display_text, meter_key, ram_limit_mb, ram_request_mb, cpu_limit_milli, "
            + "cpu_request_milli, volume_gb, price_monthly_ex, sort_key, active, created) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP())";
    public static final String OFFERING_UPDATE_FREE = "UPDATE " + C + "`uos_offering` SET name = ?, display_text = ?, sort_key = ?, active = ? WHERE id = ?";
    public static final String OFFERING_UPDATE_LOCKED = "UPDATE " + C + "`uos_offering` SET meter_key = ?, ram_limit_mb = ?, ram_request_mb = ?, cpu_limit_milli = ?, "
            + "cpu_request_milli = ?, volume_gb = ?, price_monthly_ex = ? WHERE id = ?";
    public static final String OFFERING_USED = "SELECT COUNT(*) AS n FROM " + C + "`uos_controller` WHERE offering_id = ?";
    public static final String OFFERING_DELETE = "DELETE FROM " + C + "`uos_offering` WHERE id = ?";
    public static final String OFFERING_DOMAINS = "SELECT domain_id FROM " + C + "`uos_offering_domain` WHERE offering_id = ? ORDER BY domain_id";
    public static final String OFFERING_DOMAIN_INSERT = "INSERT IGNORE INTO " + C + "`uos_offering_domain` (offering_id, domain_id) VALUES (?, ?)";
    public static final String OFFERING_DOMAIN_CLEAR = "DELETE FROM " + C + "`uos_offering_domain` WHERE offering_id = ?";

    // ------------------------------------------------------------------ controllers
    public static final String CTL_BY_ID = "SELECT * FROM " + C + "`uos_controller` WHERE id = ?";
    public static final String CTL_BY_UUID = "SELECT * FROM " + C + "`uos_controller` WHERE uuid = ?";
    public static final String CTL_LIST_ALL = "SELECT * FROM " + C + "`uos_controller` WHERE state <> 'purged' ORDER BY id DESC";
    public static final String CTL_LIST_DOMAIN_TREE = "SELECT c.* FROM " + C + "`uos_controller` c WHERE c.state <> 'purged' AND c.domain_id IN "
            + "(SELECT d.id FROM " + C + "`domain` d WHERE d.path LIKE ? AND d.removed IS NULL) ORDER BY c.id DESC";
    public static final String CTL_LIST_ACCOUNT = "SELECT * FROM " + C + "`uos_controller` WHERE state <> 'purged' AND account_id = ? ORDER BY id DESC";
    public static final String CTL_LIST_CLUSTER = "SELECT * FROM " + C + "`uos_controller` WHERE cluster_id = ? AND state <> 'purged' ORDER BY id";
    public static final String CTL_LIST_EVERYTHING = "SELECT * FROM " + C + "`uos_controller` ORDER BY id";
    public static final String CTL_COUNT_LIVE_IN_DOMAIN = "SELECT COUNT(*) AS n FROM " + C + "`uos_controller` WHERE domain_id = ? AND state IN ('creating', 'active', 'error') FOR UPDATE";
    public static final String CTL_NAME_TAKEN = "SELECT COUNT(*) AS n FROM " + C + "`uos_controller` WHERE active_name = ?";
    public static final String CTL_NAME_QUARANTINED = "SELECT COUNT(*) AS n FROM " + C + "`uos_controller` WHERE name = ? AND state = 'purged' AND setup_state = 'completed' AND removed > ?";
    public static final String CTL_INSERT = "INSERT INTO " + C + "`uos_controller` (uuid, name, active_name, domain_id, account_id, cluster_id, offering_id, namespace, uos_uuid, "
            + "version_requested, state, status, status_since, setup_mode, setup_state, setup_username, setup_password_enc, setup_console_name, backup_upload_id, stun_port, "
            + "created, created_by_user_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'creating', 'Creating', UTC_TIMESTAMP(), ?, 'pending', ?, ?, ?, ?, ?, UTC_TIMESTAMP(), ?)";
    public static final String CTL_UPDATE_STATUS = "UPDATE " + C + "`uos_controller` SET status = ?, status_detail = ?, status_since = ? WHERE id = ?";
    public static final String CTL_UPDATE_STATUS_DETAIL = "UPDATE " + C + "`uos_controller` SET status_detail = ? WHERE id = ?";
    public static final String CTL_UPDATE_STATE = "UPDATE " + C + "`uos_controller` SET state = ? WHERE id = ?";
    public static final String CTL_UPDATE_SETUP = "UPDATE " + C + "`uos_controller` SET setup_state = ?, setup_started = ? WHERE id = ?";
    public static final String CTL_UPDATE_SETUP_STATE = "UPDATE " + C + "`uos_controller` SET setup_state = ? WHERE id = ?";
    public static final String CTL_WIPE_PASSWORD = "UPDATE " + C + "`uos_controller` SET setup_password_enc = NULL WHERE id = ?";
    public static final String CTL_WIPE_STALE_PASSWORDS = "UPDATE " + C + "`uos_controller` SET setup_password_enc = NULL WHERE setup_password_enc IS NOT NULL AND created < ?";
    public static final String CTL_UPDATE_PROGRESS = "UPDATE " + C + "`uos_controller` SET restore_progress = ? WHERE id = ?";
    public static final String CTL_UPDATE_PUBLISHED = "UPDATE " + C + "`uos_controller` SET published = ? WHERE id = ?";
    public static final String CTL_UPDATE_PF = "UPDATE " + C + "`uos_controller` SET pf_rule_id = ?, node_name = ? WHERE id = ?";
    public static final String CTL_UPDATE_NODEPORT = "UPDATE " + C + "`uos_controller` SET stun_node_port = ? WHERE id = ?";
    public static final String CTL_UPDATE_VERSIONS = "UPDATE " + C + "`uos_controller` SET version_running = ?, network_version = ?, update_status = ? WHERE id = ?";
    public static final String CTL_UPDATE_SEEN = "UPDATE " + C + "`uos_controller` SET last_seen_console = ?, running_since = COALESCE(running_since, ?) WHERE id = ?";
    public static final String CTL_UPDATE_DELETING = "UPDATE " + C + "`uos_controller` SET state = 'deleting', published = 0 WHERE id = ? AND state IN ('creating', 'active', 'error')";
    public static final String CTL_RESTORE = "UPDATE " + C + "`uos_controller` SET state = 'active' WHERE id = ? AND state = 'retained'";
    public static final String CTL_PURGED = "UPDATE " + C + "`uos_controller` SET state = 'purged', active_name = NULL, published = 0, removed = UTC_TIMESTAMP() WHERE id = ?";

    // ------------------------------------------------------------------ events
    public static final String EVENT_INSERT = "INSERT INTO " + C + "`uos_controller_event` (controller_id, created, type, description, user_id, account_id, details_json) "
            + "VALUES (?, UTC_TIMESTAMP(), ?, ?, ?, ?, ?)";
    public static final String EVENT_LIST = "SELECT * FROM " + C + "`uos_controller_event` WHERE controller_id = ? ORDER BY id DESC LIMIT ? OFFSET ?";
    public static final String EVENT_LAST_OF_TYPE = "SELECT description FROM " + C + "`uos_controller_event` WHERE controller_id = ? AND type = ? ORDER BY id DESC LIMIT 1";
    public static final String EVENT_COUNT = "SELECT COUNT(*) AS n FROM " + C + "`uos_controller_event` WHERE controller_id = ?";
    public static final String EVENT_AFTER = "SELECT * FROM " + C + "`uos_controller_event` WHERE id > ? ORDER BY id LIMIT ?";

    // ------------------------------------------------------------------ retention
    public static final String RET_INSERT = "INSERT INTO " + C + "`uos_controller_retention` (controller_id, deleted_at, deleted_by_user_id, purge_after, pvc_name, pv_name, volume_uuid) "
            + "VALUES (?, UTC_TIMESTAMP(), ?, ?, ?, ?, ?)";
    public static final String RET_OPEN = "SELECT * FROM " + C + "`uos_controller_retention` WHERE controller_id = ? AND restored_at IS NULL AND purged_at IS NULL ORDER BY id DESC LIMIT 1";
    public static final String RET_RESTORE = "UPDATE " + C + "`uos_controller_retention` SET restored_at = UTC_TIMESTAMP(), restored_by_user_id = ? WHERE id = ? AND restored_at IS NULL";
    public static final String RET_PURGED = "UPDATE " + C + "`uos_controller_retention` SET purged_at = UTC_TIMESTAMP(), purge_result = ? WHERE id = ?";
    public static final String RET_RESULT = "UPDATE " + C + "`uos_controller_retention` SET purge_result = ? WHERE id = ?";
    public static final String RET_VOLUME = "UPDATE " + C + "`uos_controller_retention` SET pvc_name = ?, pv_name = ?, volume_uuid = ? WHERE id = ?";
    public static final String RET_DUE = "SELECT r.* FROM " + C + "`uos_controller_retention` r JOIN " + C + "`uos_controller` c ON c.id = r.controller_id "
            + "WHERE r.purged_at IS NULL AND r.restored_at IS NULL AND r.purge_after <= UTC_TIMESTAMP() AND c.state = 'retained'";

    // ------------------------------------------------------------------ backup upload staging
    public static final String BK_INSERT = "INSERT INTO " + C + "`uos_backup_upload` (uuid, domain_id, account_id, user_id, filename, kind, size_bytes, sha256, chunks, state, created, expires) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 'uploading', UTC_TIMESTAMP(), ?)";
    public static final String BK_BY_UUID = "SELECT * FROM " + C + "`uos_backup_upload` WHERE uuid = ?";
    public static final String BK_BY_ID = "SELECT * FROM " + C + "`uos_backup_upload` WHERE id = ?";
    public static final String BK_CHUNK_PUT = "INSERT INTO " + C + "`uos_backup_chunk` (upload_id, idx, data) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE data = VALUES(data)";
    public static final String BK_CHUNK_GET = "SELECT data FROM " + C + "`uos_backup_chunk` WHERE upload_id = ? AND idx = ?";
    public static final String BK_CHUNK_COUNT = "SELECT COUNT(*) AS n, COALESCE(SUM(LENGTH(data)), 0) AS bytes FROM " + C + "`uos_backup_chunk` WHERE upload_id = ?";
    public static final String BK_SET_CHUNKS = "UPDATE " + C + "`uos_backup_upload` SET chunks = ? WHERE id = ? AND state = 'uploading'";
    public static final String BK_COMPLETE = "UPDATE " + C + "`uos_backup_upload` SET state = 'complete', chunks = ? WHERE id = ? AND state = 'uploading'";
    public static final String BK_CONSUME = "UPDATE " + C + "`uos_backup_upload` SET state = 'consumed' WHERE id = ? AND state = 'complete'";
    public static final String BK_EXPIRE = "UPDATE " + C + "`uos_backup_upload` SET state = 'expired' WHERE state IN ('uploading', 'complete') AND expires < UTC_TIMESTAMP()";
    public static final String BK_CHUNKS_DELETE_UPLOAD = "DELETE FROM " + C + "`uos_backup_chunk` WHERE upload_id = ?";
    public static final String BK_CHUNKS_DELETE_DEAD = "DELETE c FROM " + C + "`uos_backup_chunk` c JOIN " + C + "`uos_backup_upload` u ON u.id = c.upload_id WHERE u.state IN ('consumed', 'expired')";

    // ------------------------------------------------------------------ CloudStack tables (read only)
    public static final String CS_IP = "SELECT id, uuid, public_ip_address, account_id, domain_id, vpc_id, source_network_id, state FROM " + C + "`user_ip_address` WHERE id = ?";
    public static final String CS_IP_BY_UUID = "SELECT id, uuid, public_ip_address, account_id, domain_id, vpc_id, source_network_id, state FROM " + C + "`user_ip_address` WHERE uuid = ?";
    public static final String CS_NETWORK = "SELECT id, uuid, cidr, vpc_id, network_acl_id, state FROM " + C + "`networks` WHERE id = ?";
    public static final String CS_VPC_CIDR = "SELECT cidr FROM " + C + "`vpc` WHERE id = ?";
    public static final String CS_DOMAIN = "SELECT id, uuid, name, path FROM " + C + "`domain` WHERE id = ?";
    public static final String CS_ACCOUNT_NAME = "SELECT id, uuid, account_name, domain_id FROM " + C + "`account` WHERE id = ?";
    public static final String CS_USER_NAME = "SELECT id, username FROM " + C + "`user` WHERE id = ?";
    public static final String CS_K8S = "SELECT id, uuid, name FROM " + C + "`kubernetes_cluster` WHERE id = ?";
    public static final String CS_HALO_MAPPED = "SELECT COUNT(*) AS n FROM " + C + "`halo_customer_mapping` WHERE scope = 'domain' AND domain_id = ? AND voided = 0 AND valid_to IS NULL";
    public static final String CS_PF_ON_IP = "SELECT f.id, f.uuid, f.state, f.protocol, f.start_port, f.end_port, p.dest_ip_address, p.dest_port_start, p.instance_id, "
            + "(SELECT t.`value` FROM " + C + "`resource_tags` t WHERE t.resource_id = f.id AND t.resource_type = 'PortForwardingRule' AND t.`key` = 'unifios.controller' LIMIT 1) AS controller_tag "
            + "FROM " + C + "`firewall_rules` f JOIN " + C + "`port_forwarding_rules` p ON p.id = f.id WHERE f.ip_address_id = ? AND f.purpose = 'PortForwarding' AND f.removed IS NULL";
    public static final String CS_PF_BY_ID = "SELECT f.id, f.uuid, f.state, f.protocol, f.start_port, f.end_port, p.dest_ip_address, p.dest_port_start, p.instance_id, "
            + "(SELECT t.`value` FROM " + C + "`resource_tags` t WHERE t.resource_id = f.id AND t.resource_type = 'PortForwardingRule' AND t.`key` = 'unifios.controller' LIMIT 1) AS controller_tag "
            + "FROM " + C + "`firewall_rules` f JOIN " + C + "`port_forwarding_rules` p ON p.id = f.id WHERE f.id = ? AND f.removed IS NULL";
    public static final String CS_NODE_VMS = "SELECT m.vm_id, v.host_name, n.ip4_address FROM " + C + "`kubernetes_cluster_vm_map` m JOIN " + C + "`vm_instance` v ON v.id = m.vm_id "
            + "JOIN " + C + "`nics` n ON n.instance_id = m.vm_id AND n.network_id = ? AND n.removed IS NULL WHERE m.cluster_id = ?";
    public static final String CS_VOLUME_PRESENT = "SELECT COUNT(*) AS n FROM " + C + "`volumes` WHERE uuid = ? AND removed IS NULL AND state NOT IN ('Expunged', 'Expunging', 'Destroy')";
    public static final String CS_ACL_UDP = "SELECT r.id, r.start_port, r.end_port, r.protocol, r.traffic_type, r.action FROM " + C + "`network_acl_item` r JOIN " + C + "`networks` n ON n.network_acl_id = r.acl_id "
            + "WHERE n.id = ? AND r.state = 'Active' AND r.traffic_type = 'Ingress' AND r.action = 'Allow'";

    private Sql() {
    }

    /** Every statement above, for the EXPLAIN audit. */
    public static List<String> all() {
        List<String> out = new ArrayList<>();
        for (Field f : Sql.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && Modifier.isPublic(f.getModifiers()) && f.getType() == String.class) {
                try {
                    out.add((String) f.get(null));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return out;
    }
}
