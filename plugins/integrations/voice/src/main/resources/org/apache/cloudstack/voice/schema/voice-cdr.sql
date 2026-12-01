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

-- Voice cdr tables (DESIGN.md sections 1.3 and 6.11). All times are UTC. Plain CREATE TABLE IF NOT EXISTS statements only.
-- Retention is forever (D20). The indexes are the ones DESIGN 6.11 lists plus three for the rating, attribution and apply passes.

CREATE TABLE IF NOT EXISTS `cloud`.`voice_cdr` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `provider_id` bigint unsigned NOT NULL,
  `call_id` varchar(128) NOT NULL,
  `carrier_time` varchar(19) NOT NULL,
  `start_utc` datetime NOT NULL,
  `usage_day` date NOT NULL,
  `direction` varchar(8) NOT NULL,
  `state` varchar(16) NOT NULL,
  `duration_s` int NOT NULL DEFAULT 0,
  `rateplan` varchar(64) DEFAULT NULL,
  `price_inc` decimal(12,5) NOT NULL DEFAULT 0,
  `source` varchar(32) DEFAULT NULL,
  `destination` varchar(32) DEFAULT NULL,
  `sip_auth_user` varchar(32) DEFAULT NULL,
  `divert_masked` varchar(255) DEFAULT NULL,
  `divert_did` varchar(20) DEFAULT NULL,
  `trunk_id` bigint unsigned DEFAULT NULL,
  `did_id` bigint unsigned DEFAULT NULL,
  `domain_id` bigint unsigned DEFAULT NULL,
  `attribution` enum('sipauth','cid','source_did','dest_did','divert_did','none') NOT NULL DEFAULT 'none',
  `category` varchar(16) DEFAULT NULL,
  `offering_id` bigint unsigned DEFAULT NULL,
  `cost_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `charge_ex` decimal(14,6) DEFAULT NULL,
  `plan_seconds` int NOT NULL DEFAULT 0,
  `rate_error` varchar(64) DEFAULT NULL,
  `origin` enum('export','uninvoiced','invoice','billingrecon') NOT NULL,
  `invoice_number` varchar(32) DEFAULT NULL,
  `exception` varchar(32) DEFAULT NULL,
  `imported` datetime(3) NOT NULL,
  `rated` datetime(3) DEFAULT NULL,
  `bill_snapshot_id` bigint unsigned DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_cdr_key` (`provider_id`, `call_id`, `carrier_time`),
  KEY `idx_voice_cdr_domain_time` (`domain_id`, `start_utc`),
  KEY `idx_voice_cdr_billing` (`domain_id`, `bill_snapshot_id`, `start_utc`),
  KEY `idx_voice_cdr_trunk_time` (`trunk_id`, `start_utc`),
  KEY `idx_voice_cdr_did_time` (`did_id`, `start_utc`),
  KEY `idx_voice_cdr_time` (`start_utc`),
  KEY `idx_voice_cdr_snapshot` (`bill_snapshot_id`, `start_utc`),
  KEY `idx_voice_cdr_unrated` (`rated`, `start_utc`),
  KEY `idx_voice_cdr_attribution` (`attribution`, `start_utc`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_bill_snapshot` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `period_key` varchar(40) NOT NULL,
  `period_from` datetime NOT NULL,
  `period_to` datetime NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `calls` int NOT NULL DEFAULT 0,
  `seconds` bigint NOT NULL DEFAULT 0,
  `amount_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `trueup_calls` int NOT NULL DEFAULT 0,
  `trueup_seconds` bigint NOT NULL DEFAULT 0,
  `trueup_amount_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `did_lines_json` mediumtext DEFAULT NULL,
  `allowance_left_json` mediumtext DEFAULT NULL,
  `state` enum('previewed','applied','superseded') NOT NULL DEFAULT 'previewed',
  `halo_run_uuid` varchar(40) DEFAULT NULL,
  `created` datetime(3) NOT NULL,
  `applied` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_bill_snapshot_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_bill_snapshot_read` (`period_key`, `domain_id`, `created`),
  KEY `idx_voice_bill_snapshot_domain` (`domain_id`, `state`),
  KEY `idx_voice_bill_snapshot_period` (`state`, `period_from`, `period_to`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_cdr_reconcile` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `invoice_number` varchar(32) NOT NULL,
  `invoice_date` date DEFAULT NULL,
  `period_from` datetime DEFAULT NULL,
  `period_to` datetime DEFAULT NULL,
  `invoice_rows` int NOT NULL DEFAULT 0,
  `present_rows` int NOT NULL DEFAULT 0,
  `inserted_rows` int NOT NULL DEFAULT 0,
  `inserted_in_closed_periods` int NOT NULL DEFAULT 0,
  `extra_rows` int NOT NULL DEFAULT 0,
  `invoice_total` decimal(14,4) DEFAULT NULL,
  `cdr_total` decimal(14,4) DEFAULT NULL,
  `state` enum('fetched','reconciled','mismatch','accepted') NOT NULL DEFAULT 'fetched',
  `accepted_by` bigint unsigned DEFAULT NULL,
  `accept_reason` varchar(255) DEFAULT NULL,
  `detail` varchar(1024) DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_cdr_reconcile_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_cdr_reconcile_invoice` (`provider_id`, `invoice_number`),
  KEY `idx_voice_cdr_reconcile_date` (`invoice_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_usage_daily` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `usage_day` date NOT NULL,
  `domain_id` bigint unsigned NOT NULL DEFAULT 0,
  `subject_type` enum('domain','trunk') NOT NULL,
  `subject_key` varchar(40) NOT NULL DEFAULT '',
  `category` varchar(16) NOT NULL,
  `calls` int NOT NULL DEFAULT 0,
  `seconds` bigint NOT NULL DEFAULT 0,
  `cost_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `charge_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `built` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_usage_daily` (`usage_day`, `domain_id`, `subject_type`, `subject_key`, `category`),
  KEY `idx_voice_usage_daily_domain` (`domain_id`, `usage_day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_cdr_coverage` (
  `provider_id` bigint unsigned NOT NULL,
  `kind` enum('export','uninvoiced') NOT NULL,
  `carrier_date` date NOT NULL,
  `fetched_at` datetime NOT NULL,
  PRIMARY KEY (`provider_id`, `kind`, `carrier_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_cdr_alert` (
  `domain_id` bigint unsigned NOT NULL,
  `period_key` varchar(40) NOT NULL,
  `kind` varchar(24) NOT NULL,
  `amount` decimal(14,6) NOT NULL DEFAULT 0,
  `raised` datetime NOT NULL,
  PRIMARY KEY (`domain_id`, `period_key`, `kind`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
