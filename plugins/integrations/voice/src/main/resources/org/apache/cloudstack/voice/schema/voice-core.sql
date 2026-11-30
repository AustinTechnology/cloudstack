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

-- Voice core tables (DESIGN.md section 1.3). Applied idempotently by the core SchemaInstaller at start-up.
-- Fork-only: not wired into the CloudStack upgrade path. All times are UTC. Validity windows are [valid_from, valid_to).
-- Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every statement a plain
-- CREATE TABLE IF NOT EXISTS with no semicolon inside a literal or a comment. Columns added later go through addColumnIfMissing.

CREATE TABLE IF NOT EXISTS `cloud`.`voice_provider` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(128) NOT NULL,
  `type` varchar(16) NOT NULL DEFAULT 'otw',
  `account_ref` varchar(32) NOT NULL,
  `netsip_account` varchar(32) DEFAULT NULL,
  `base_url` varchar(255) NOT NULL,
  `username` varchar(255) NOT NULL,
  `password_enc` varchar(2048) DEFAULT NULL,
  `enabled` tinyint NOT NULL DEFAULT 1,
  `last_ok` datetime DEFAULT NULL,
  `last_error` varchar(1024) DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_provider_uuid` (`uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_assignment` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `subject_type` enum('trunk','did','dialplan','callflow','ipnd_location','pbx') NOT NULL,
  `provider_id` bigint unsigned DEFAULT NULL,
  `subject_key` varchar(64) NOT NULL,
  `shared` tinyint NOT NULL DEFAULT 0,
  `domain_id` bigint unsigned NOT NULL,
  `valid_from` datetime NOT NULL,
  `valid_to` datetime DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `voided` datetime DEFAULT NULL,
  `voided_by` bigint unsigned DEFAULT NULL,
  `void_reason` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_assignment_uuid` (`uuid`),
  KEY `idx_voice_assignment_subject` (`subject_type`, `provider_id`, `subject_key`, `valid_from`),
  KEY `idx_voice_assignment_domain` (`domain_id`, `subject_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_event` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `resource_type` varchar(32) NOT NULL,
  `resource_uuid` varchar(64) NOT NULL,
  `event_type` varchar(64) NOT NULL,
  `description` varchar(1024) DEFAULT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_event_uuid` (`uuid`),
  KEY `idx_voice_event_resource` (`resource_type`, `resource_uuid`, `created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_job` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `resource_type` varchar(32) NOT NULL,
  `resource_uuid` varchar(64) NOT NULL,
  `kind` varchar(64) NOT NULL,
  `state` enum('Running','Completed','Failed','TimedOut') NOT NULL DEFAULT 'Running',
  `mode` enum('dryrun','live') NOT NULL DEFAULT 'dryrun',
  `vendor_ref` varchar(128) DEFAULT NULL,
  `steps_json` mediumtext DEFAULT NULL,
  `request_redacted` mediumtext DEFAULT NULL,
  `result` mediumtext DEFAULT NULL,
  `error` varchar(2048) DEFAULT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `started` datetime NOT NULL,
  `ended` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_job_uuid` (`uuid`),
  KEY `idx_voice_job_resource` (`resource_type`, `resource_uuid`, `started`),
  KEY `idx_voice_job_state` (`state`, `started`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_sync_cursor` (
  `stream` varchar(40) NOT NULL,
  `target_id` bigint unsigned NOT NULL DEFAULT 0,
  `cursor_value` varchar(255) DEFAULT NULL,
  `last_run` datetime DEFAULT NULL,
  `last_ok` datetime DEFAULT NULL,
  `last_error` varchar(2048) DEFAULT NULL,
  `consecutive_failures` int NOT NULL DEFAULT 0,
  PRIMARY KEY (`stream`, `target_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_pbx` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `kind` enum('yeastar_pse','3cx','ata','other') NOT NULL,
  `name` varchar(128) NOT NULL,
  `vm_uuid` varchar(40) DEFAULT NULL,
  `base_url` varchar(255) DEFAULT NULL,
  `tls_sha256` varchar(64) DEFAULT NULL,
  `api_client_id_enc` varchar(2048) DEFAULT NULL,
  `api_secret_enc` varchar(2048) DEFAULT NULL,
  `admin_password_enc` varchar(2048) DEFAULT NULL,
  `trunk_id` bigint unsigned DEFAULT NULL,
  `version` varchar(32) DEFAULT NULL,
  `capacity_json` varchar(1024) DEFAULT NULL,
  `health` enum('unknown','ok','degraded','down') NOT NULL DEFAULT 'unknown',
  `setup_state` enum('none','pending','running','completed','failed','stopped_by_watchdog') NOT NULL DEFAULT 'none',
  `setup_started` datetime DEFAULT NULL,
  `running_since` datetime DEFAULT NULL,
  `watchdog_stopped` datetime DEFAULT NULL,
  `last_sync` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_pbx_uuid` (`uuid`),
  KEY `idx_voice_pbx_vm` (`vm_uuid`),
  KEY `idx_voice_pbx_setup` (`kind`, `setup_state`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_pbx_extension` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `pbx_id` bigint unsigned NOT NULL,
  `pbx_ext_id` bigint NOT NULL,
  `number` varchar(32) NOT NULL,
  `name` varchar(128) DEFAULT NULL,
  `online` tinyint NOT NULL DEFAULT 0,
  `last_seen` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_pbx_extension_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_pbx_extension_ext` (`pbx_id`, `pbx_ext_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
