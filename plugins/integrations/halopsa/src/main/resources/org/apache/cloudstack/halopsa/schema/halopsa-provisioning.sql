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
-- HaloPSA provisioning tables (DESIGN.md section 2.5). Applied idempotently by the core SchemaInstaller after halopsa-core.sql.
-- Plain CREATE TABLE IF NOT EXISTS only; CloudStack objects are referenced by uuid.

CREATE TABLE IF NOT EXISTS `cloud`.`halo_order_catalog` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `halo_item_id` bigint NOT NULL,
  `kind` enum('vm','network','vpc','public_ip','volume') NOT NULL,
  `zone_uuid` varchar(40) DEFAULT NULL,
  `service_offering_uuid` varchar(40) DEFAULT NULL,
  `disk_offering_uuid` varchar(40) DEFAULT NULL,
  `template_uuid` varchar(40) DEFAULT NULL,
  `network_offering_uuid` varchar(40) DEFAULT NULL,
  `vpc_offering_uuid` varchar(40) DEFAULT NULL,
  `defaults_json` text DEFAULT NULL,
  `enabled` tinyint NOT NULL DEFAULT 1,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_order_catalog_uuid` (`uuid`),
  UNIQUE KEY `uk_halo_order_catalog_item` (`halo_item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_order` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `halo_salesorder_id` bigint NOT NULL,
  `halo_quote_id` bigint DEFAULT NULL,
  `halo_client_id` bigint NOT NULL,
  `halo_change_seq` bigint DEFAULT NULL,
  `halo_last_update` datetime DEFAULT NULL,
  `mapping_id` bigint unsigned DEFAULT NULL,
  `state` varchar(32) NOT NULL,
  `status_note` varchar(1024) DEFAULT NULL,
  `plan_json` mediumtext DEFAULT NULL,
  `plan_revision` int NOT NULL DEFAULT 0,
  `needs_input_json` text DEFAULT NULL,
  `overrides_json` text DEFAULT NULL,
  `approved_by` bigint unsigned DEFAULT NULL,
  `approved` tinyint NOT NULL DEFAULT 0,
  `approved_at` datetime DEFAULT NULL,
  `ticket_link_id` bigint unsigned DEFAULT NULL,
  `halo_ticket_id` bigint DEFAULT NULL,
  `failure_reason` varchar(2048) DEFAULT NULL,
  `created` datetime NOT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_order_uuid` (`uuid`),
  UNIQUE KEY `uk_halo_order_so` (`halo_salesorder_id`),
  KEY `idx_halo_order_state` (`state`),
  KEY `idx_halo_order_client` (`halo_client_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_order_line` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `order_id` bigint unsigned NOT NULL,
  `halo_line_id` bigint NOT NULL,
  `halo_item_id` bigint DEFAULT NULL,
  `item_name` varchar(255) DEFAULT NULL,
  `quantity` decimal(18,4) NOT NULL DEFAULT 0,
  `description` text DEFAULT NULL,
  `catalog_id` bigint unsigned DEFAULT NULL,
  `params_json` text DEFAULT NULL,
  `state` enum('mapped','billing_only','unmapped','needs_input') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_order_line` (`order_id`, `halo_line_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_deploy_job` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `order_id` bigint unsigned NOT NULL,
  `order_line_id` bigint unsigned DEFAULT NULL,
  `seq` int NOT NULL,
  `step` enum('create_domain','create_account','create_mapping','set_limits','create_network','deploy_vm','ensure_asset','ticket_note','so_status') NOT NULL,
  `natural_key` varchar(190) NOT NULL,
  `params_json` text DEFAULT NULL,
  `state` enum('pending','running','succeeded','failed','skipped','rolled_back') NOT NULL DEFAULT 'pending',
  `async_job_id` bigint DEFAULT NULL,
  `result_type` varchar(32) DEFAULT NULL,
  `result_uuid` varchar(64) DEFAULT NULL,
  `attempts` int NOT NULL DEFAULT 0,
  `error` varchar(2048) DEFAULT NULL,
  `started` datetime DEFAULT NULL,
  `finished` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_deploy_job_uuid` (`uuid`),
  UNIQUE KEY `uk_halo_deploy_job_key` (`natural_key`),
  KEY `idx_halo_deploy_job_order` (`order_id`, `seq`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
