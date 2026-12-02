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
-- Recovery Labs core tables (DESIGN 2.2, P16). Applied idempotently by the core SchemaInstaller at start-up, in file-name order.
-- Fork-only: not wired into the CloudStack upgrade path. All times are UTC.
-- Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every statement a plain
-- CREATE TABLE IF NOT EXISTS with no semicolon inside a literal or a comment. Columns added later go through addColumnIfMissing.

CREATE TABLE IF NOT EXISTS `cloud`.`rl_source` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(128) NOT NULL,
  `kind` enum('vbr','cc_recovery') NOT NULL DEFAULT 'vbr',
  `url` varchar(255) NOT NULL,
  `username` varchar(255) NOT NULL,
  `password_enc` varchar(2048) DEFAULT NULL,
  `pve_plugin_ext_id` varchar(64) DEFAULT NULL,
  `vspc` tinyint NOT NULL DEFAULT 0,
  `max_concurrent_restores` int NOT NULL DEFAULT 2,
  `cc_site` varchar(64) DEFAULT NULL,
  `copy_method` varchar(64) DEFAULT NULL,
  `copy_refreshed` datetime DEFAULT NULL,
  `readiness` varchar(16) NOT NULL DEFAULT 'Unknown',
  `readiness_detail` text DEFAULT NULL,
  `last_tested` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_source_uuid` (`uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_lab` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(128) NOT NULL,
  `target_id` bigint unsigned DEFAULT NULL,
  `network_template` varchar(32) NOT NULL DEFAULT 'isolated',
  `max_vms` int NOT NULL DEFAULT 10,
  `max_vcpu` int NOT NULL DEFAULT 16,
  `max_ram_gb` int NOT NULL DEFAULT 64,
  `max_disk_gb` int NOT NULL DEFAULT 2000,
  `max_concurrent_runs` int NOT NULL DEFAULT 1,
  `node_affinity` varchar(128) DEFAULT NULL,
  `verifier` text DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_lab_uuid` (`uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_job` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(128) NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `halo_client_id` bigint DEFAULT NULL,
  `source_id` bigint unsigned NOT NULL,
  `lab_id` bigint unsigned NOT NULL,
  `restore_point_policy` varchar(64) NOT NULL DEFAULT 'latest',
  `max_rp_age_hours` int NOT NULL DEFAULT 48,
  `failure_policy` varchar(24) NOT NULL DEFAULT 'stop_dependents',
  `halo_notes` varchar(16) NOT NULL DEFAULT 'on_failure',
  `retention_days` int DEFAULT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'Enabled',
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_job_uuid` (`uuid`),
  KEY `idx_rl_job_domain` (`domain_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_job_vm` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `job_id` bigint unsigned NOT NULL,
  `name` varchar(128) NOT NULL,
  `backup_object_ref` varchar(255) NOT NULL,
  `boot_group` int NOT NULL DEFAULT 1,
  `depends_on` varchar(255) DEFAULT NULL,
  `required` tinyint NOT NULL DEFAULT 1,
  `no_agent` tinyint NOT NULL DEFAULT 0,
  `hw_profile` text DEFAULT NULL,
  `test_ip` varchar(64) DEFAULT NULL,
  `boot_timeout_min` int DEFAULT NULL,
  `checks` mediumtext DEFAULT NULL,
  `evidence` mediumtext DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_job_vm_uuid` (`uuid`),
  KEY `idx_rl_job_vm_job` (`job_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_run` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `job_id` bigint unsigned NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `halo_client_id` bigint DEFAULT NULL,
  `trigger_kind` varchar(16) NOT NULL DEFAULT 'manual',
  `started_by` bigint unsigned DEFAULT NULL,
  `phase` varchar(16) NOT NULL DEFAULT 'QUEUED',
  `status` varchar(16) NOT NULL DEFAULT 'In Progress',
  `result` varchar(32) DEFAULT NULL,
  `vlan` int DEFAULT NULL,
  `worker` varchar(64) DEFAULT NULL,
  `verifier_ref` varchar(128) DEFAULT NULL,
  `queued` datetime NOT NULL,
  `started` datetime DEFAULT NULL,
  `ended` datetime DEFAULT NULL,
  `msid` bigint DEFAULT NULL,
  `lease_until` datetime DEFAULT NULL,
  `deadline` datetime DEFAULT NULL,
  `manifest_sha256` varchar(64) DEFAULT NULL,
  `dry_run` tinyint NOT NULL DEFAULT 0,
  `policy` varchar(64) DEFAULT NULL,
  `cancel_requested` tinyint NOT NULL DEFAULT 0,
  `teardown_incomplete` tinyint NOT NULL DEFAULT 0,
  `released` tinyint NOT NULL DEFAULT 0,
  `queue_reason` varchar(512) DEFAULT NULL,
  `message` varchar(1024) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_run_uuid` (`uuid`),
  KEY `idx_rl_run_job` (`job_id`, `phase`),
  KEY `idx_rl_run_domain` (`domain_id`, `queued`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_run_vm` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `run_id` bigint unsigned NOT NULL,
  `job_vm_id` bigint unsigned NOT NULL,
  `name` varchar(128) NOT NULL,
  `boot_group` int NOT NULL DEFAULT 1,
  `required` tinyint NOT NULL DEFAULT 1,
  `rp_id` varchar(128) DEFAULT NULL,
  `rp_time` datetime DEFAULT NULL,
  `rpo_age_sec` bigint DEFAULT NULL,
  `restore_session_id` varchar(128) DEFAULT NULL,
  `lab_vmid` varchar(64) DEFAULT NULL,
  `lab_node` varchar(64) DEFAULT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'PENDING',
  `checks_json` mediumtext DEFAULT NULL,
  `screenshot_evidence_id` varchar(64) DEFAULT NULL,
  `file_evidence_ids` text DEFAULT NULL,
  `boot_seconds` int DEFAULT NULL,
  `warnings` text DEFAULT NULL,
  `error` varchar(1024) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_run_vm_uuid` (`uuid`),
  KEY `idx_rl_run_vm_run` (`run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_resource` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `run_id` bigint unsigned NOT NULL,
  `kind` varchar(24) NOT NULL,
  `ext_ref` varchar(255) NOT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'intended',
  `detail` varchar(512) DEFAULT NULL,
  `created` datetime NOT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_rl_resource_run` (`run_id`, `state`),
  KEY `idx_rl_resource_state` (`state`, `kind`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_history` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `resource_type` varchar(32) NOT NULL,
  `resource_uuid` varchar(64) NOT NULL,
  `event_type` varchar(64) NOT NULL,
  `description` varchar(1024) NOT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_history_uuid` (`uuid`),
  KEY `idx_rl_history_resource` (`resource_type`, `resource_uuid`, `created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_alert_state` (
  `alert_key` varchar(128) NOT NULL,
  `state` varchar(16) NOT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`alert_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
