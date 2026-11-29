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

-- HaloPSA core tables (DESIGN.md section 2.1). Applied idempotently by the core SchemaInstaller at start-up.
-- Fork-only: not wired into the CloudStack upgrade path. All times are UTC. Validity windows are [valid_from, valid_to).
-- Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every statement a plain
-- CREATE TABLE IF NOT EXISTS, with no trailing comments and no semicolons inside strings or comments.
-- No foreign keys to core CloudStack tables (resources expunge): CloudStack objects are referenced by uuid.

CREATE TABLE IF NOT EXISTS `cloud`.`halo_provider` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(255) NOT NULL,
  `base_url` varchar(255) NOT NULL,
  `auth_url` varchar(255) NOT NULL,
  `tenant` varchar(128) DEFAULT NULL,
  `client_id` varchar(255) NOT NULL,
  `client_secret` varchar(1024) NOT NULL,
  `scope` varchar(64) NOT NULL DEFAULT 'all',
  `enabled` tinyint NOT NULL DEFAULT 1,
  `webhook_secret` varchar(1024) DEFAULT NULL,
  `created` datetime NOT NULL,
  `updated` datetime DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_provider_uuid` (`uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_customer_mapping` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned DEFAULT NULL,
  `halo_client_id` bigint NOT NULL,
  `halo_client_name` varchar(255) DEFAULT NULL,
  `scope` enum('domain','project','resource') NOT NULL,
  `domain_id` bigint unsigned DEFAULT NULL,
  `domain_uuid` varchar(40) DEFAULT NULL,
  `project_uuid` varchar(40) DEFAULT NULL,
  `resource_type` varchar(64) DEFAULT NULL,
  `resource_uuid` varchar(40) DEFAULT NULL,
  `service_class` enum('customer','managed-service','internal') NOT NULL DEFAULT 'customer',
  `billable` tinyint NOT NULL DEFAULT 1,
  `halo_site_id` bigint DEFAULT NULL,
  `halo_recurring_invoice_id` bigint DEFAULT NULL,
  `valid_from` datetime NOT NULL,
  `valid_to` datetime DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `ended_by` bigint unsigned DEFAULT NULL,
  `ended` datetime DEFAULT NULL,
  `note` varchar(1024) DEFAULT NULL,
  `voided` tinyint NOT NULL DEFAULT 0,
  `voided_by` bigint unsigned DEFAULT NULL,
  `voided_reason` varchar(512) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_customer_mapping_uuid` (`uuid`),
  KEY `idx_halo_customer_mapping_domain` (`domain_id`, `valid_from`),
  KEY `idx_halo_customer_mapping_client` (`halo_client_id`),
  KEY `idx_halo_customer_mapping_resource` (`resource_type`, `resource_uuid`),
  KEY `idx_halo_customer_mapping_project` (`project_uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_history` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `resource_type` varchar(64) NOT NULL,
  `resource_uuid` varchar(64) NOT NULL,
  `feature` varchar(32) NOT NULL,
  `event_type` varchar(64) NOT NULL,
  `description` varchar(2048) DEFAULT NULL,
  `halo_object_type` varchar(64) DEFAULT NULL,
  `halo_object_id` bigint DEFAULT NULL,
  `outbox_id` bigint unsigned DEFAULT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_history_uuid` (`uuid`),
  KEY `idx_halo_history_resource` (`resource_type`, `resource_uuid`, `created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_outbox` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned DEFAULT NULL,
  `feature` varchar(32) NOT NULL,
  `operation` varchar(64) NOT NULL,
  `natural_key` varchar(255) NOT NULL,
  `method` varchar(8) NOT NULL,
  `path` varchar(255) NOT NULL,
  `payload_json` mediumtext DEFAULT NULL,
  `mode` enum('dryrun','live') NOT NULL,
  `state` enum('planned','dry_run','sent','verified','no_change','rejected','unknown','superseded') NOT NULL,
  `http_status` int DEFAULT NULL,
  `response_summary` varchar(2048) DEFAULT NULL,
  `halo_object_type` varchar(64) DEFAULT NULL,
  `halo_object_id` bigint DEFAULT NULL,
  `attempts` int NOT NULL DEFAULT 0,
  `error` varchar(2048) DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `sent` datetime DEFAULT NULL,
  `verified` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_outbox_uuid` (`uuid`),
  KEY `idx_halo_outbox_key` (`natural_key`, `state`),
  KEY `idx_halo_outbox_feature` (`feature`, `state`),
  KEY `idx_halo_outbox_created` (`created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_sync_cursor` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `provider_id` bigint unsigned DEFAULT NULL,
  `stream` varchar(64) NOT NULL,
  `cursor_value` varchar(1024) DEFAULT NULL,
  `last_run` datetime DEFAULT NULL,
  `last_success` datetime DEFAULT NULL,
  `last_error` varchar(2048) DEFAULT NULL,
  `consecutive_failures` int NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_sync_cursor_stream` (`stream`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_client_cache` (
  `halo_client_id` bigint NOT NULL,
  `name` varchar(255) DEFAULT NULL,
  `inactive` tinyint NOT NULL DEFAULT 0,
  `toplevel_id` bigint DEFAULT NULL,
  `refreshed` datetime NOT NULL,
  PRIMARY KEY (`halo_client_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_webhook_receipt` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `received` datetime NOT NULL,
  `body_sha256` varchar(64) NOT NULL,
  `event` varchar(128) DEFAULT NULL,
  `entity_type` varchar(64) DEFAULT NULL,
  `entity_id` bigint DEFAULT NULL,
  `verified` tinyint NOT NULL DEFAULT 0,
  `outcome` varchar(64) DEFAULT NULL,
  `remote_addr` varchar(64) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_halo_webhook_receipt_sha` (`body_sha256`, `received`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
