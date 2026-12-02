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
-- Recovery Labs scheduler + UI lane: rl_schedule (DESIGN 3.5). Owned by the scheduler + UI lane.
-- Rules are those of 10-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon in a literal or a comment, and no
-- foreign keys into another lane's tables. Applied idempotently by the core SchemaInstaller in file-name order.
-- pending, last_run_id and no_capacity_skips belong to the 60 s tick (the wait of a queued run and the skips in a row). The tick moves next_fire with a compare-and-set, so two management servers fire a schedule once.

CREATE TABLE IF NOT EXISTS `cloud`.`rl_schedule` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `job_id` bigint unsigned NOT NULL,
  `cron` varchar(128) NOT NULL,
  `window_end_minutes` int NOT NULL DEFAULT 120,
  `state` varchar(16) NOT NULL DEFAULT 'Active',
  `next_fire` datetime DEFAULT NULL,
  `last_fire` datetime DEFAULT NULL,
  `last_run_id` bigint unsigned DEFAULT NULL,
  `pending` tinyint NOT NULL DEFAULT 0,
  `no_capacity_skips` int NOT NULL DEFAULT 0,
  `created_by` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rl_schedule_uuid` (`uuid`),
  KEY `idx_rl_schedule_job` (`job_id`),
  KEY `idx_rl_schedule_due` (`state`, `next_fire`),
  KEY `idx_rl_schedule_pending` (`pending`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
