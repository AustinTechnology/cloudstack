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

-- Voice phones tables (DESIGN.md sections 1.3 and 18). Plain CREATE TABLE IF NOT EXISTS, so applying the file twice is safe; later columns
-- are added through SchemaInstaller.addColumnIfMissing. The RPS PIN is not stored: it is read live from the PBX on an admin request.
-- LimitService counts voice_phone(pbx_id, state, removed) per domain (core DESIGN 12.2 item 3), hence the pbx_id index.
CREATE TABLE IF NOT EXISTS `cloud`.`voice_phone` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `mac` char(12) NOT NULL,
  `vendor` varchar(32) NOT NULL DEFAULT 'Yealink',
  `model` varchar(64) DEFAULT NULL,
  `firmware` varchar(64) DEFAULT NULL,
  `template_name` varchar(128) DEFAULT NULL,
  `pbx_id` bigint unsigned DEFAULT NULL,
  `pbx_phone_id` bigint DEFAULT NULL,
  `ext_number` varchar(32) DEFAULT NULL,
  `ext_name` varchar(128) DEFAULT NULL,
  `provisioning_method` varchar(32) DEFAULT NULL,
  `reg_status` varchar(16) DEFAULT NULL,
  `state` enum('Active','Missing','Removed') NOT NULL DEFAULT 'Active',
  `missed_polls` int NOT NULL DEFAULT 0,
  `first_seen` datetime NOT NULL,
  `last_seen` datetime DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_phone_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_phone_mac` (`mac`),
  KEY `idx_voice_phone_pbx` (`pbx_id`),
  KEY `idx_voice_phone_state` (`state`, `last_seen`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
