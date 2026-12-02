-- Licensed to the Apache Software Foundation (ASF) under one
-- or more contributor license agreements.  See the NOTICE file
-- distributed with this work for additional information
-- regarding copyright ownership.  The ASF licenses this file
-- to you under the Apache License, Version 2.0 (the
-- "License"); you may not use this file except in compliance
-- with the License.  You may obtain a copy of the License at
--
--   http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing,
-- software distributed under the License is distributed on an
-- "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
-- KIND, either express or implied.  See the License for the
-- specific language governing permissions and limitations
-- under the License.

-- UniFi OS Controllers tables (DESIGN.md section 1.3). Applied idempotently by SchemaInstaller at start-up. Fork-only: not wired into the
-- CloudStack upgrade path. All times are UTC. Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every
-- statement a plain CREATE TABLE IF NOT EXISTS or a guarded INSERT, with no semicolon inside a literal or a comment. Columns added later go through
-- SchemaInstaller.addColumnIfMissing.

CREATE TABLE IF NOT EXISTS `cloud`.`uos_cluster` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(64) NOT NULL,
  `kubernetes_cluster_id` bigint unsigned NOT NULL,
  `api_url` varchar(255) NOT NULL,
  `ca_pem` text NOT NULL,
  `sa_token_enc` text DEFAULT NULL,
  `network_id` bigint unsigned NOT NULL,
  `ingress_ip_id` bigint unsigned NOT NULL,
  `base_domain` varchar(128) NOT NULL DEFAULT 'uos.austincloud.com.au',
  `registry_pull` varchar(128) NOT NULL DEFAULT 'localhost:30500',
  `pod_cidr` varchar(64) NOT NULL DEFAULT '10.244.0.0/16',
  `service_cidr` varchar(64) NOT NULL DEFAULT '10.96.0.0/12',
  `vpc_cidr` varchar(64) DEFAULT NULL,
  `node_cidr` varchar(64) DEFAULT NULL,
  `stun_port_start` int NOT NULL,
  `stun_port_end` int NOT NULL,
  `placement` enum('enabled','disabled') NOT NULL DEFAULT 'enabled',
  `health` enum('unknown','ok','degraded','unreachable') NOT NULL DEFAULT 'unknown',
  `health_detail` varchar(255) DEFAULT NULL,
  `acl_ok` tinyint NOT NULL DEFAULT 0,
  `last_reconcile` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_uos_cluster_uuid` (`uuid`),
  KEY `idx_uos_cluster_k8s` (`kubernetes_cluster_id`, `removed`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_offering` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(64) NOT NULL,
  `display_text` varchar(255) DEFAULT NULL,
  `meter_key` varchar(32) NOT NULL,
  `ram_limit_mb` int NOT NULL,
  `ram_request_mb` int NOT NULL,
  `cpu_limit_milli` int NOT NULL,
  `cpu_request_milli` int NOT NULL,
  `volume_gb` int NOT NULL,
  `price_monthly_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `sort_key` int NOT NULL DEFAULT 0,
  `active` tinyint NOT NULL DEFAULT 1,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_uos_offering_uuid` (`uuid`),
  KEY `idx_uos_offering_sort` (`removed`, `sort_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_offering_domain` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `offering_id` bigint unsigned NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_uos_offering_domain` (`offering_id`, `domain_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_controller` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(32) NOT NULL,
  `active_name` varchar(32) DEFAULT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `account_id` bigint unsigned NOT NULL,
  `cluster_id` bigint unsigned NOT NULL,
  `offering_id` bigint unsigned NOT NULL,
  `namespace` varchar(64) NOT NULL,
  `uos_uuid` varchar(40) NOT NULL,
  `version_requested` varchar(16) NOT NULL,
  `version_running` varchar(16) DEFAULT NULL,
  `network_version` varchar(32) DEFAULT NULL,
  `update_status` varchar(255) DEFAULT NULL,
  `state` enum('creating','active','deleting','retained','purging','purged','error') NOT NULL DEFAULT 'creating',
  `status` varchar(24) NOT NULL DEFAULT 'Creating',
  `status_detail` varchar(255) DEFAULT NULL,
  `status_since` datetime DEFAULT NULL,
  `setup_mode` enum('new','restore_unf','restore_unifi') NOT NULL DEFAULT 'new',
  `setup_state` enum('pending','running','completed','failed') NOT NULL DEFAULT 'pending',
  `setup_username` varchar(64) DEFAULT NULL,
  `setup_password_enc` varchar(1024) DEFAULT NULL,
  `setup_console_name` varchar(64) DEFAULT NULL,
  `setup_started` datetime DEFAULT NULL,
  `backup_upload_id` bigint unsigned DEFAULT NULL,
  `restore_progress` tinyint NOT NULL DEFAULT 0,
  `stun_port` int NOT NULL,
  `stun_node_port` int DEFAULT NULL,
  `pf_rule_id` bigint unsigned DEFAULT NULL,
  `node_name` varchar(128) DEFAULT NULL,
  `published` tinyint NOT NULL DEFAULT 0,
  `last_seen_console` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `created_by_user_id` bigint unsigned DEFAULT NULL,
  `running_since` datetime DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_uos_controller_uuid` (`uuid`),
  UNIQUE KEY `uk_uos_controller_active_name` (`active_name`),
  KEY `idx_uos_controller_domain` (`domain_id`, `state`),
  KEY `idx_uos_controller_account` (`account_id`, `state`),
  KEY `idx_uos_controller_cluster` (`cluster_id`, `state`),
  KEY `idx_uos_controller_offering` (`offering_id`),
  KEY `idx_uos_controller_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_stun_port` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `cluster_id` bigint unsigned NOT NULL,
  `port` int NOT NULL,
  `controller_id` bigint unsigned DEFAULT NULL,
  `state` enum('free','allocated','held') NOT NULL DEFAULT 'free',
  `updated` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_uos_stun_port` (`cluster_id`, `port`),
  KEY `idx_uos_stun_port_state` (`cluster_id`, `state`, `port`),
  KEY `idx_uos_stun_port_controller` (`controller_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_controller_event` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `controller_id` bigint unsigned NOT NULL,
  `created` datetime NOT NULL,
  `type` varchar(40) NOT NULL,
  `description` varchar(1024) NOT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `account_id` bigint unsigned DEFAULT NULL,
  `details_json` text DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_uos_controller_event` (`controller_id`, `id`),
  KEY `idx_uos_controller_event_type` (`type`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_controller_retention` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `controller_id` bigint unsigned NOT NULL,
  `deleted_at` datetime NOT NULL,
  `deleted_by_user_id` bigint unsigned DEFAULT NULL,
  `purge_after` datetime NOT NULL,
  `pvc_name` varchar(128) DEFAULT NULL,
  `pv_name` varchar(128) DEFAULT NULL,
  `volume_uuid` varchar(64) DEFAULT NULL,
  `restored_at` datetime DEFAULT NULL,
  `restored_by_user_id` bigint unsigned DEFAULT NULL,
  `purged_at` datetime DEFAULT NULL,
  `purge_result` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_uos_retention_controller` (`controller_id`, `id`),
  KEY `idx_uos_retention_due` (`purged_at`, `restored_at`, `purge_after`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_backup_upload` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `account_id` bigint unsigned NOT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `filename` varchar(255) NOT NULL,
  `kind` enum('unf','unifi') NOT NULL,
  `size_bytes` bigint NOT NULL,
  `sha256` varchar(64) NOT NULL,
  `chunks` int NOT NULL DEFAULT 0,
  `state` enum('uploading','complete','consumed','expired') NOT NULL DEFAULT 'uploading',
  `created` datetime NOT NULL,
  `expires` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_uos_backup_upload_uuid` (`uuid`),
  KEY `idx_uos_backup_upload_expiry` (`state`, `expires`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`uos_backup_chunk` (
  `upload_id` bigint unsigned NOT NULL,
  `idx` int NOT NULL,
  `data` mediumblob NOT NULL,
  PRIMARY KEY (`upload_id`, `idx`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Seed size offerings (DESIGN P8; section 12 prices, ex GST per month). Guarded: a re-run, or an admin who changed the list, changes nothing.
INSERT INTO `cloud`.`uos_offering` (`uuid`, `name`, `display_text`, `meter_key`, `ram_limit_mb`, `ram_request_mb`, `cpu_limit_milli`, `cpu_request_milli`, `volume_gb`, `price_monthly_ex`, `sort_key`, `active`, `created`)
SELECT UUID(), s.name, s.display_text, s.meter_key, s.ram_limit_mb, s.ram_request_mb, s.cpu_limit_milli, s.cpu_request_milli, s.volume_gb, s.price_monthly_ex, s.sort_key, 1, UTC_TIMESTAMP() FROM (
  SELECT 'Small' AS name, '2 GiB RAM, 2 vCPU, 20 GiB storage' AS display_text, 'small' AS meter_key, 2048 AS ram_limit_mb, 1200 AS ram_request_mb, 2000 AS cpu_limit_milli, 250 AS cpu_request_milli, 20 AS volume_gb, 20.000000 AS price_monthly_ex, 10 AS sort_key
  UNION ALL SELECT 'Medium', '3 GiB RAM, 2 vCPU, 40 GiB storage', 'medium', 3072, 2048, 2000, 250, 40, 30.000000, 20
  UNION ALL SELECT 'Large', '4 GiB RAM, 4 vCPU, 80 GiB storage', 'large', 4096, 3072, 4000, 500, 80, 40.000000, 30
) s WHERE NOT EXISTS (SELECT 1 FROM `cloud`.`uos_offering`);

-- ==== BILLING SECTION: the billing lane appends its tables below this line. Core leaves it empty. ====

-- The meter source's frozen snapshots (DESIGN 1.3, 8.3): read() records the key of what it returned, applied() freezes it.
CREATE TABLE IF NOT EXISTS `cloud`.`uos_billing_snapshot` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `snapshot_key` varchar(64) NOT NULL,
  `period_key` varchar(64) NOT NULL,
  `period_from` datetime NOT NULL,
  `period_to` datetime NOT NULL,
  `rows_json` mediumtext NOT NULL,
  `created` datetime NOT NULL,
  `applied_run_uuid` varchar(64) DEFAULT NULL,
  `applied_at` datetime DEFAULT NULL,
  `domain_ids` text DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_uos_billing_snapshot_key` (`snapshot_key`),
  KEY `idx_uos_billing_snapshot_period` (`period_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
