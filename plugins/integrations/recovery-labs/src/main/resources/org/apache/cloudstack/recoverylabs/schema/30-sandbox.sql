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
-- Recovery Labs sandbox lane tables (DESIGN 2.2, 6): rl_vlan (the lab VLAN pool, state free, leased or quarantined) and rl_script (stored verifier scripts, one row per version). Owned by the sandbox lane.
-- Rules are those of 10-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon in a literal or a comment, and no
-- foreign keys into another lane's tables. Applied idempotently by the core SchemaInstaller in file-name order.

CREATE TABLE IF NOT EXISTS `cloud`.`rl_vlan` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `vlan` int unsigned NOT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'free',
  `run_id` bigint unsigned DEFAULT NULL,
  `leased` datetime DEFAULT NULL,
  `quarantined` datetime DEFAULT NULL,
  `reason` varchar(512) DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_vlan_uuid` (`uuid`),
  UNIQUE KEY `uk_rl_vlan_vlan` (`vlan`),
  KEY `idx_rl_vlan_state` (`state`, `vlan`),
  KEY `idx_rl_vlan_run` (`run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_script` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(64) NOT NULL,
  `version` int unsigned NOT NULL,
  `description` varchar(512) DEFAULT NULL,
  `interpreter` varchar(16) NOT NULL DEFAULT 'sh',
  `timeout_sec` int unsigned NOT NULL DEFAULT 300,
  `body` mediumtext NOT NULL,
  `created_by` varchar(128) DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_script_uuid` (`uuid`),
  UNIQUE KEY `uk_rl_script_version` (`name`, `version`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
