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
-- Recovery Labs evidence lane tables: rl_worker, rl_evidence (DESIGN 2.2). Owned by the evidence lane; core ships this file empty so the lane only replaces it.
-- Rules are those of 10-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon in a literal or a comment, and no
-- foreign keys into another lane's tables. Applied idempotently by the core SchemaInstaller in file-name order.

CREATE TABLE IF NOT EXISTS `cloud`.`rl_worker` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(64) NOT NULL,
  `host` varchar(255) NOT NULL,
  `port` int NOT NULL DEFAULT 22,
  `ssh_user` varchar(64) NOT NULL DEFAULT 'rlworker',
  `private_key_enc` text DEFAULT NULL,
  `public_key` varchar(1024) DEFAULT NULL,
  `host_key` varchar(1024) DEFAULT NULL,
  `pyz_sha256` varchar(64) DEFAULT NULL,
  `running_pyz_sha256` varchar(64) DEFAULT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'Pending',
  `last_result` varchar(1024) DEFAULT NULL,
  `last_tested` datetime DEFAULT NULL,
  `capabilities` text DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_worker_uuid` (`uuid`),
  KEY `idx_rl_worker_removed` (`removed`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_evidence` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `run_id` bigint unsigned DEFAULT NULL,
  `run_uuid` varchar(40) DEFAULT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `vm_name` varchar(128) DEFAULT NULL,
  `kind` varchar(16) NOT NULL,
  `name` varchar(255) NOT NULL,
  `object_key` varchar(600) NOT NULL,
  `sha256` varchar(64) NOT NULL,
  `size` bigint NOT NULL DEFAULT 0,
  `content_type` varchar(100) DEFAULT NULL,
  `method` varchar(32) DEFAULT NULL,
  `meta` text DEFAULT NULL,
  `captured` datetime NOT NULL,
  `created` datetime NOT NULL,
  `purged` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_evidence_uuid` (`uuid`),
  KEY `idx_rl_evidence_run` (`run_id`, `vm_name`),
  KEY `idx_rl_evidence_run_uuid` (`run_uuid`),
  KEY `idx_rl_evidence_purge` (`purged`, `run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`rl_evidence_store` (
  `id` tinyint unsigned NOT NULL,
  `endpoint` varchar(255) DEFAULT NULL,
  `public_endpoint` varchar(255) DEFAULT NULL,
  `region` varchar(64) NOT NULL DEFAULT 'us-east-1',
  `validate_ssl` tinyint NOT NULL DEFAULT 1,
  `access_key_enc` text DEFAULT NULL,
  `secret_key_enc` text DEFAULT NULL,
  `last_result` varchar(1024) DEFAULT NULL,
  `last_tested` datetime DEFAULT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
