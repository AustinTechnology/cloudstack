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

-- Managed File Shares, identity lane (DESIGN.md sections 3.5 and 6). Applied idempotently by the core SchemaInstaller at start-up.
-- Fork-only: not wired into the CloudStack upgrade path. All times are UTC. Same installer rules as fileshare-core.sql.
-- One row per file server that has had a group or a directory test. No credential is ever stored here: the join account is used for one job.

CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_directory` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `server_id` bigint unsigned NOT NULL COMMENT 'fileshare_server.id',
  `admin_group` varchar(255) DEFAULT NULL COMMENT 'file share admins group, full control on every new share root',
  `last_test_json` text DEFAULT NULL COMMENT 'the checks of the last directory test',
  `last_test_at` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_fileshare_directory__uuid` (`uuid`),
  UNIQUE KEY `uc_fileshare_directory__server` (`server_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
