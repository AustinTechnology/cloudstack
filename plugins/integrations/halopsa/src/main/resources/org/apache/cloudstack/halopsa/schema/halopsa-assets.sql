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

-- HaloPSA assets tables (DESIGN.md section 2.2). Applied idempotently by the core SchemaInstaller after halopsa-core.sql.
-- Plain CREATE TABLE IF NOT EXISTS only; CloudStack objects are referenced by uuid.

CREATE TABLE IF NOT EXISTS `cloud`.`halo_asset_type_map` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `resource_type` varchar(40) NOT NULL,
  `halo_asset_type_id` bigint DEFAULT NULL,
  `key_field_id` bigint DEFAULT NULL,
  `field_map_json` text DEFAULT NULL,
  `inactive_status_id` bigint DEFAULT NULL,
  `enabled` tinyint NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_asset_type_map_type` (`resource_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_asset_link` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `resource_type` varchar(40) NOT NULL,
  `resource_uuid` varchar(40) NOT NULL,
  `resource_name` varchar(255) DEFAULT NULL,
  `mapping_id` bigint unsigned DEFAULT NULL,
  `halo_client_id` bigint NOT NULL,
  `halo_site_id` bigint DEFAULT NULL,
  `halo_asset_id` bigint DEFAULT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'pending',
  `dirty` tinyint NOT NULL DEFAULT 0,
  `dirty_reason` varchar(255) DEFAULT NULL,
  `last_payload_hash` varchar(64) DEFAULT NULL,
  `last_synced` datetime DEFAULT NULL,
  `last_error` varchar(2000) DEFAULT NULL,
  `domain_id` bigint DEFAULT NULL,
  `account_id` bigint DEFAULT NULL,
  `created` datetime NOT NULL,
  `deactivated` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_asset_link_uuid` (`uuid`),
  UNIQUE KEY `uk_halo_asset_link_resource` (`resource_type`, `resource_uuid`, `halo_client_id`),
  KEY `idx_halo_asset_link_asset` (`halo_asset_id`),
  KEY `idx_halo_asset_link_state` (`state`, `dirty`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
