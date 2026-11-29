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

-- Voice numbers tables (DESIGN.md sections 1.3 and 13). Applied idempotently by the core SchemaInstaller at start-up.
-- Plain CREATE TABLE IF NOT EXISTS statements only (see the installer rules at the top of voice-core.sql). All times are UTC.
-- No password column exists anywhere: SIP passwords are never stored (D14); they are read live from the carrier on a reveal.
-- Indexes voice_trunk(sip_user), voice_trunk(carrier_id) and voice_did(number) are required by core's LimitService and the assignment joins.
-- miss_count implements "removed after two consecutive misses" (DESIGN 3.1).

CREATE TABLE IF NOT EXISTS `cloud`.`voice_trunk` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `type` enum('sip','teams_dr','teams_oc') NOT NULL DEFAULT 'sip',
  `carrier_id` varchar(64) NOT NULL,
  `sip_user` varchar(32) DEFAULT NULL,
  `alias` varchar(128) DEFAULT NULL,
  `cid_number` varchar(32) DEFAULT NULL,
  `subnets` varchar(512) DEFAULT NULL,
  `ip_auth` varchar(512) DEFAULT NULL,
  `channel_limit` int DEFAULT NULL,
  `geoip` varchar(128) DEFAULT NULL,
  `teams_domain` varchar(255) DEFAULT NULL,
  `teams_tenant` varchar(255) DEFAULT NULL,
  `parent_sip_user` varchar(32) DEFAULT NULL,
  `reg_state` varchar(16) NOT NULL DEFAULT 'unknown',
  `reg_user_agent` varchar(128) DEFAULT NULL,
  `reg_checked` datetime DEFAULT NULL,
  `reg_since` datetime DEFAULT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'Active',
  `miss_count` tinyint unsigned NOT NULL DEFAULT 0,
  `last_seen` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_trunk_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_trunk_carrier` (`provider_id`, `type`, `carrier_id`),
  KEY `idx_voice_trunk_sip_user` (`sip_user`),
  KEY `idx_voice_trunk_carrier_id` (`carrier_id`),
  KEY `idx_voice_trunk_state` (`state`, `removed`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_did` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `number` varchar(20) NOT NULL,
  `range_size` int NOT NULL DEFAULT 1,
  `is_range` tinyint NOT NULL DEFAULT 0,
  `kind` enum('geographic','13','1300','1800','mobile','other') NOT NULL DEFAULT 'geographic',
  `alias` varchar(128) DEFAULT NULL,
  `ipnd_location_id` varchar(32) DEFAULT NULL,
  `status` varchar(32) DEFAULT NULL,
  `first_destination` varchar(255) DEFAULT NULL,
  `destinations_json` text,
  `destinations_read` datetime DEFAULT NULL,
  `miss_count` tinyint unsigned NOT NULL DEFAULT 0,
  `last_seen` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_did_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_did_number` (`provider_id`, `number`),
  KEY `idx_voice_did_number` (`number`),
  KEY `idx_voice_did_range` (`is_range`),
  KEY `idx_voice_did_first_dest` (`first_destination`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_did_trunk` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `did_id` bigint unsigned NOT NULL,
  `trunk_id` bigint unsigned DEFAULT NULL,
  `valid_from` datetime NOT NULL,
  `valid_to` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_voice_did_trunk_did` (`did_id`, `valid_from`),
  KEY `idx_voice_did_trunk_trunk` (`trunk_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_dialplan` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `carrier_id` varchar(32) NOT NULL,
  `name` varchar(255) NOT NULL,
  `active` tinyint NOT NULL DEFAULT 1,
  `destinations_json` text,
  `destinations_read` datetime DEFAULT NULL,
  `editable` tinyint NOT NULL DEFAULT 1,
  `miss_count` tinyint unsigned NOT NULL DEFAULT 0,
  `last_seen` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_dialplan_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_dialplan_carrier` (`provider_id`, `carrier_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_ipnd_location` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `carrier_id` varchar(32) NOT NULL,
  `name` varchar(255) DEFAULT NULL,
  `formatted_address` varchar(512) DEFAULT NULL,
  `missing_fields` varchar(255) DEFAULT NULL,
  `miss_count` tinyint unsigned NOT NULL DEFAULT 0,
  `last_seen` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_ipnd_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_ipnd_carrier` (`provider_id`, `carrier_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_callflow` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `carrier_id` varchar(32) NOT NULL,
  `name` varchar(255) DEFAULT NULL,
  `assigned_numbers` varchar(2048) DEFAULT NULL,
  `active_version` varchar(64) DEFAULT NULL,
  `miss_count` tinyint unsigned NOT NULL DEFAULT 0,
  `last_seen` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_callflow_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_callflow_carrier` (`provider_id`, `carrier_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
