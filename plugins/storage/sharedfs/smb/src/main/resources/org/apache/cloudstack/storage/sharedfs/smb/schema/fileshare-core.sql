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

-- Managed File Shares core tables (DESIGN.md section 3.5). Applied idempotently by the core SchemaInstaller at start-up.
-- Fork-only: not wired into the CloudStack upgrade path. All times are UTC.
-- Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every statement a plain
-- CREATE TABLE IF NOT EXISTS with no semicolon inside a literal or a comment. Columns added later go through addColumnIfMissing.
-- Lane tables (shares, snapshots) live in their own fileshare-<lane>.sql files.

CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_server` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `sharedfs_id` bigint unsigned NOT NULL COMMENT 'shared_filesystem.id of the gateway',
  `flavor` varchar(16) NOT NULL,
  `hostname` varchar(15) NOT NULL COMMENT 'NetBIOS name',
  `fqdn` varchar(255) DEFAULT NULL,
  `ip_mode` enum('dhcp','static') NOT NULL DEFAULT 'dhcp',
  `static_ip` varchar(45) DEFAULT NULL,
  `netmask` varchar(45) DEFAULT NULL,
  `gateway` varchar(45) DEFAULT NULL,
  `dns_servers` varchar(255) DEFAULT NULL,
  `allowed_cidrs` varchar(1024) DEFAULT NULL,
  `realm` varchar(255) DEFAULT NULL,
  `netbios_domain` varchar(15) DEFAULT NULL,
  `ou` varchar(512) DEFAULT NULL,
  `directory_state` enum('not_joined','joining','joined','degraded','unreachable','failed') NOT NULL DEFAULT 'not_joined',
  `health` enum('unknown','ok','degraded','down') NOT NULL DEFAULT 'unknown',
  `agent_version` varchar(32) DEFAULT NULL,
  `capacity_bytes` bigint unsigned DEFAULT NULL,
  `used_bytes` bigint unsigned DEFAULT NULL,
  `last_status_json` mediumtext DEFAULT NULL,
  `last_seen` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_fileshare_server__uuid` (`uuid`),
  UNIQUE KEY `uc_fileshare_server__sharedfs_id` (`sharedfs_id`),
  KEY `i_fileshare_server__removed` (`removed`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_job` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `server_id` bigint unsigned NOT NULL,
  `kind` varchar(64) NOT NULL,
  `state` enum('Running','Completed','Failed','TimedOut') NOT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `request_json` text DEFAULT NULL COMMENT 'redacted, never a secret',
  `result_json` mediumtext DEFAULT NULL,
  `secret_enc` text DEFAULT NULL COMMENT 'identity only: an encrypted credential for the job, wiped when it ends',
  `expires` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `finished` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_fileshare_job__uuid` (`uuid`),
  KEY `i_fileshare_job__server_state` (`server_id`,`state`),
  KEY `i_fileshare_job__state_created` (`state`,`created`),
  KEY `i_fileshare_job__secret` (`secret_enc`(1),`expires`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_event` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `server_id` bigint unsigned NOT NULL,
  `share_id` bigint unsigned DEFAULT NULL,
  `type` varchar(64) NOT NULL,
  `description` varchar(1024) NOT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_fileshare_event__uuid` (`uuid`),
  KEY `i_fileshare_event__server_created` (`server_id`,`created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
