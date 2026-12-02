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
-- Recovery Labs reports lane tables (DESIGN 2.2, 3.7): rl_report. Owned by the reports lane.
-- Rules are those of 10-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon in a literal or a comment, and no
-- foreign keys into another lane's tables. Applied idempotently by the core SchemaInstaller in file-name order.
-- A report is never edited after it is written (a regenerated report is a new row). Only the Halo note columns change, when a note is sent.
-- The body is kept here as well as in the evidence bucket (object_key), so a report can be shown when the bucket has no public endpoint.
-- sched_key is set only on a scheduled monthly report: its unique key stops two management servers writing the same month twice.

CREATE TABLE IF NOT EXISTS `cloud`.`rl_report` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `kind` varchar(16) NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `halo_client_id` bigint DEFAULT NULL,
  `job_id` bigint unsigned DEFAULT NULL,
  `run_id` bigint unsigned DEFAULT NULL,
  `run_uuid` varchar(40) DEFAULT NULL,
  `period` varchar(7) DEFAULT NULL,
  `name` varchar(255) NOT NULL,
  `trigger_kind` varchar(16) NOT NULL DEFAULT 'run',
  `result` varchar(32) DEFAULT NULL,
  `summary` varchar(512) DEFAULT NULL,
  `object_key` varchar(600) DEFAULT NULL,
  `evidence_id` varchar(64) DEFAULT NULL,
  `store_detail` varchar(512) DEFAULT NULL,
  `sha256` varchar(64) NOT NULL,
  `size` bigint NOT NULL DEFAULT 0,
  `body` mediumtext NOT NULL,
  `sched_key` varchar(64) DEFAULT NULL,
  `generated` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `halo_note_state` varchar(16) NOT NULL DEFAULT 'none',
  `halo_note_detail` varchar(1024) DEFAULT NULL,
  `halo_note_text` text DEFAULT NULL,
  `halo_dedupe` varchar(160) DEFAULT NULL,
  `halo_ticket_id` bigint DEFAULT NULL,
  `halo_sent` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_report_uuid` (`uuid`),
  UNIQUE KEY `uk_rl_report_sched` (`sched_key`),
  KEY `idx_rl_report_domain` (`domain_id`, `generated`),
  KEY `idx_rl_report_run` (`run_id`, `generated`),
  KEY `idx_rl_report_job_dedupe` (`job_id`, `halo_dedupe`),
  KEY `idx_rl_report_generated` (`generated`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
