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

-- HaloPSA billing tables (DESIGN.md section 2.3). Applied idempotently by the core SchemaInstaller after halopsa-core.sql.
-- Same installer rules as core: plain CREATE TABLE IF NOT EXISTS, no trailing comments, no semicolons inside strings or comments.
-- Quantities are DECIMAL so fractions of a GB-day are kept. Usage days are GMT days (P5). All times are UTC.

CREATE TABLE IF NOT EXISTS `cloud`.`halo_sku_map` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(255) NOT NULL,
  `halo_item_id` bigint NOT NULL,
  `model` enum('subscription','metered','priced') NOT NULL,
  `source` enum('VCPU','RAM_GB','VOLUME_GB','SPLA_VCPU','PUBLIC_IP','VPC','BACKUP_GB','VM_SNAPSHOT_GB','VOLUME_SNAPSHOT_GB','BANDWIDTH_GB','VM_COUNT','EXTERNAL') NOT NULL,
  `filter_json` varchar(2000) DEFAULT NULL,
  `basis` enum('allocated','running') NOT NULL DEFAULT 'allocated',
  `min_per_vm` decimal(10,2) DEFAULT NULL,
  `rounding` enum('ceil','round2') NOT NULL DEFAULT 'ceil',
  `enabled` tinyint NOT NULL DEFAULT 1,
  `valid_from` datetime NOT NULL,
  `valid_to` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_sku_map_uuid` (`uuid`),
  KEY `idx_halo_sku_map_item` (`halo_item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_billing_line_claim` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `halo_client_id` bigint NOT NULL,
  `halo_recurring_invoice_id` bigint NOT NULL,
  `halo_line_id` bigint NOT NULL,
  `halo_item_id` bigint NOT NULL,
  `sku_map_id` bigint unsigned NOT NULL,
  `claimed_by` bigint DEFAULT NULL,
  `claimed` datetime NOT NULL,
  `released_by` bigint DEFAULT NULL,
  `released` datetime DEFAULT NULL,
  `open_line_key` bigint DEFAULT NULL,
  `open_client_sku` varchar(64) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_claim_uuid` (`uuid`),
  UNIQUE KEY `uk_halo_claim_open_line` (`open_line_key`),
  UNIQUE KEY `uk_halo_claim_open_client_sku` (`open_client_sku`),
  KEY `idx_halo_claim_client` (`halo_client_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_billing_run` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `kind` enum('monthly','correction') NOT NULL,
  `period` varchar(7) NOT NULL,
  `period_start` datetime NOT NULL,
  `period_end` datetime NOT NULL,
  `mode` varchar(10) DEFAULT NULL,
  `usage_complete_through` datetime DEFAULT NULL,
  `state` enum('collecting','preview','approved','applying','applied','partially_applied','failed','cancelled','superseded') NOT NULL,
  `supersedes_run_id` bigint unsigned DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `created` datetime NOT NULL,
  `approved_by` bigint DEFAULT NULL,
  `approved` datetime DEFAULT NULL,
  `applied_by` bigint DEFAULT NULL,
  `applied` datetime DEFAULT NULL,
  `totals_json` mediumtext,
  `error` varchar(2000) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_run_uuid` (`uuid`),
  KEY `idx_halo_run_period` (`period`, `kind`, `state`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_billing_detail` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `run_id` bigint unsigned NOT NULL,
  `usage_day` date NOT NULL,
  `mapping_id` bigint DEFAULT NULL,
  `halo_client_id` bigint DEFAULT NULL,
  `resource_type` varchar(40) DEFAULT NULL,
  `resource_uuid` varchar(64) DEFAULT NULL,
  `resource_name` varchar(255) DEFAULT NULL,
  `domain_uuid` varchar(64) DEFAULT NULL,
  `sku_map_id` bigint unsigned NOT NULL,
  `quantity` decimal(18,6) NOT NULL,
  `excluded_reason` varchar(64) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_halo_detail_run` (`run_id`, `halo_client_id`, `sku_map_id`),
  KEY `idx_halo_detail_mapping` (`mapping_id`),
  KEY `idx_halo_detail_excluded` (`run_id`, `excluded_reason`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_billing_line` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `run_id` bigint unsigned NOT NULL,
  `halo_client_id` bigint NOT NULL,
  `halo_client_name` varchar(255) DEFAULT NULL,
  `claim_id` bigint unsigned DEFAULT NULL,
  `halo_recurring_invoice_id` bigint DEFAULT NULL,
  `halo_line_id` bigint DEFAULT NULL,
  `halo_item_id` bigint NOT NULL,
  `sku_map_id` bigint unsigned NOT NULL,
  `line_kind` enum('quantity','metered','priced','adjustment','correction') NOT NULL,
  `raw_qty` decimal(18,6) DEFAULT NULL,
  `halo_qty_at_preview` decimal(18,6) DEFAULT NULL,
  `last_written_qty` decimal(18,6) DEFAULT NULL,
  `proposed_qty` decimal(18,6) DEFAULT NULL,
  `unit_price_seen` decimal(18,4) DEFAULT NULL,
  `item_decimals` int DEFAULT NULL,
  `ri_next_creation` datetime DEFAULT NULL,
  `state` enum('planned','no_change','conflict','unclaimed','missing_line','excluded','late','dry_run','applied','rejected','unknown','manual','blocked') NOT NULL,
  `outbox_id` bigint unsigned DEFAULT NULL,
  `correction_of_line_id` bigint unsigned DEFAULT NULL,
  `note` varchar(1000) DEFAULT NULL,
  `proposed_price` decimal(18,4) DEFAULT NULL,
  `last_written_price` decimal(18,4) DEFAULT NULL,
  `proposed_description` varchar(1000) DEFAULT NULL,
  `source_key` varchar(40) DEFAULT NULL,
  `snapshot_key` varchar(100) DEFAULT NULL,
  `domain_ids` varchar(1000) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_bline_uuid` (`uuid`),
  KEY `idx_halo_bline_run` (`run_id`, `halo_client_id`),
  KEY `idx_halo_bline_claim` (`claim_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- External priced meters (section 19): the enums of tables created by an earlier release gain the new values.
-- A MODIFY to the full definition is idempotent: applied again it changes nothing. The new halo_billing_line columns are added by BillingStore.ensureColumns.
ALTER TABLE `cloud`.`halo_sku_map` MODIFY `model` enum('subscription','metered','priced') NOT NULL;

ALTER TABLE `cloud`.`halo_sku_map` MODIFY `source` enum('VCPU','RAM_GB','VOLUME_GB','SPLA_VCPU','PUBLIC_IP','VPC','BACKUP_GB','VM_SNAPSHOT_GB','VOLUME_SNAPSHOT_GB','BANDWIDTH_GB','VM_COUNT','EXTERNAL') NOT NULL;

ALTER TABLE `cloud`.`halo_billing_line` MODIFY `line_kind` enum('quantity','metered','priced','adjustment','correction') NOT NULL;

ALTER TABLE `cloud`.`halo_billing_line` MODIFY `state` enum('planned','no_change','conflict','unclaimed','missing_line','excluded','late','dry_run','applied','rejected','unknown','manual','blocked') NOT NULL;
