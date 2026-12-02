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
-- Recovery Labs restore lane tables: rl_target (DESIGN 2.2, 3.2). Owned by the restore lane.
-- Rules are those of 10-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon in a literal or a comment, and no
-- foreign keys into another lane's tables. Applied idempotently by the core SchemaInstaller in file-name order.
-- tokensecret_enc is the Proxmox lab token secret, encrypted with DBEncryptionUtil, write-only, never returned.

CREATE TABLE IF NOT EXISTS `cloud`.`rl_target` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(128) NOT NULL,
  `kind` enum('proxmox','kvm') NOT NULL DEFAULT 'proxmox',
  `cluster_id` bigint unsigned DEFAULT NULL,
  `pve_api` varchar(255) DEFAULT NULL,
  `token_id` varchar(255) DEFAULT NULL,
  `tokensecret_enc` varchar(2048) DEFAULT NULL,
  `validate_ssl` tinyint NOT NULL DEFAULT 0,
  `pool` varchar(64) NOT NULL DEFAULT 'recoverylabs',
  `vmid_min` int NOT NULL DEFAULT 990000,
  `vmid_max` int NOT NULL DEFAULT 990999,
  `tag` varchar(64) NOT NULL DEFAULT 'recoverylabs',
  `bridge` varchar(32) NOT NULL DEFAULT 'vmbr0',
  `staging_storage` varchar(64) DEFAULT 'veeam-restore',
  `restore_storage` varchar(64) DEFAULT NULL,
  `verifier_template` varchar(32) DEFAULT NULL,
  `worker_id` bigint unsigned DEFAULT NULL,
  `max_concurrent_runs` int NOT NULL DEFAULT 2,
  `readiness` varchar(16) NOT NULL DEFAULT 'Unknown',
  `readiness_detail` text DEFAULT NULL,
  `last_tested` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_target_uuid` (`uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
