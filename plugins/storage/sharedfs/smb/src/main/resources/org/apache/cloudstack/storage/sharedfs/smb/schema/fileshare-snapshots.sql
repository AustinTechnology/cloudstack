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
-- Managed File Shares snapshot tables (DESIGN.md sections 3.5 and 8.1, snapshots lane). Applied idempotently by the core SchemaInstaller.
-- Fork-only: not wired into the CloudStack upgrade path. All times are UTC.
-- Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every statement a plain
-- CREATE TABLE IF NOT EXISTS with no semicolon inside a literal or a comment.

-- One row per snapshot of a file server. A snapshot covers every share at the same GMT token. Rows are soft-removed. A failed
-- scheduled attempt stays visible until the next success so that consecutive failures can be counted.
CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_snapshot` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `server_id` bigint unsigned NOT NULL COMMENT 'fileshare_server.id',
  `gmt_token` varchar(32) NOT NULL COMMENT '@GMT-YYYY.MM.DD-HH.MM.SS in UTC, the Previous Versions token',
  `kind` enum('scheduled','manual') NOT NULL,
  `state` enum('creating','ready','deleting','failed') NOT NULL DEFAULT 'creating',
  `description` varchar(255) DEFAULT NULL,
  `user_id` bigint unsigned DEFAULT NULL COMMENT 'who asked, NULL for the schedule',
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_fileshare_snapshot__uuid` (`uuid`),
  UNIQUE KEY `uc_fileshare_snapshot__server_token` (`server_id`,`gmt_token`),
  KEY `i_fileshare_snapshot__server_removed` (`server_id`,`removed`),
  KEY `i_fileshare_snapshot__kind_server_created` (`kind`,`server_id`,`created`),
  KEY `i_fileshare_snapshot__state_created` (`state`,`created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- At most one row per file server. No row means the default policy: weekdays 07:00, 12:00 and 17:00 AWST, keep 15 plus 4 weekly.
CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_snapshot_policy` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `server_id` bigint unsigned NOT NULL COMMENT 'fileshare_server.id',
  `schedule` enum('off','hourly','daily') NOT NULL DEFAULT 'hourly',
  `hours_csv` varchar(64) DEFAULT NULL COMMENT 'hours of the day 0-23 in the policy time zone, comma separated',
  `days_csv` varchar(40) NOT NULL DEFAULT 'MON,TUE,WED,THU,FRI',
  `timezone` varchar(64) NOT NULL DEFAULT 'Australia/Perth',
  `keep_hourly` int unsigned NOT NULL DEFAULT 15 COMMENT 'newest scheduled snapshots kept',
  `keep_daily` int unsigned NOT NULL DEFAULT 0 COMMENT 'last scheduled snapshot of each of this many newest days kept',
  `keep_weekly` int unsigned NOT NULL DEFAULT 4 COMMENT 'last scheduled snapshot of each of this many newest weeks kept',
  `user_id` bigint unsigned DEFAULT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_fileshare_snapshot_policy__uuid` (`uuid`),
  UNIQUE KEY `uc_fileshare_snapshot_policy__server` (`server_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
