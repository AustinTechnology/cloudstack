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

-- Managed File Shares, shares lane (DESIGN.md sections 3.5 and 5). Applied idempotently by the core SchemaInstaller at start-up.
-- Fork-only: not wired into the CloudStack upgrade path. All times are UTC. Same installer rules as fileshare-core.sql.
-- live_name is the lower-case name while the share is live and NULL once it is removed, so the unique key refuses a duplicate name on a server
-- (SMB share names are case-insensitive) without blocking the reuse of the name of a removed share.

CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_share` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `server_id` bigint unsigned NOT NULL COMMENT 'fileshare_server.id',
  `name` varchar(80) NOT NULL,
  `live_name` varchar(80) DEFAULT NULL,
  `path` varchar(255) NOT NULL,
  `description` varchar(255) DEFAULT NULL,
  `abe` tinyint(1) NOT NULL DEFAULT 1 COMMENT 'access based enumeration',
  `quota_bytes` bigint unsigned DEFAULT NULL COMMENT 'NULL: no quota',
  `acl_json` text DEFAULT NULL COMMENT 'initial root permissions: fullcontrol, change and read lists of groups or users',
  `acl_generation` int unsigned NOT NULL DEFAULT 1 COMMENT 'raised when the lists are supplied again, so the agent re-applies them',
  `state` enum('creating','ready','deleting','failed') NOT NULL DEFAULT 'creating',
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_fileshare_share__uuid` (`uuid`),
  UNIQUE KEY `uc_fileshare_share__server_live_name` (`server_id`,`live_name`),
  KEY `i_fileshare_share__server_removed` (`server_id`,`removed`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
