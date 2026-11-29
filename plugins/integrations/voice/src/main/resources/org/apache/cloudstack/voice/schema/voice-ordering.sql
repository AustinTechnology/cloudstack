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

-- Voice ordering tables (DESIGN.md sections 1.3 and 14). Plain CREATE TABLE IF NOT EXISTS statements, no semicolon inside a literal or a comment.

-- A quote is a row in state quoted (free). Submitting it is billable: the row moves quoted, submitted, sent, completed, or failed, or
-- timedout (the order may have reached the carrier but its numbers are not visible yet). State is a varchar, not the design's four-value enum,
-- because sent and timedout are distinct outcomes the finish-order step needs.
CREATE TABLE IF NOT EXISTS `cloud`.`voice_order` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `kind` varchar(12) NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `suburb` varchar(80) DEFAULT NULL,
  `ipnd_location_id` varchar(20) DEFAULT NULL,
  `ipnd_location_name` varchar(255) DEFAULT NULL,
  `range_size` int NOT NULL DEFAULT 1,
  `price_month` varchar(16) NOT NULL,
  `setup_fee` varchar(16) DEFAULT NULL,
  `quote_expires` datetime NOT NULL,
  `state` varchar(12) NOT NULL DEFAULT 'quoted',
  `numbers` varchar(255) DEFAULT NULL,
  `before_numbers` mediumtext DEFAULT NULL,
  `routing_json` mediumtext DEFAULT NULL,
  `job_uuid` varchar(40) DEFAULT NULL,
  `error` varchar(1024) DEFAULT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_order_uuid` (`uuid`),
  KEY `idx_voice_order_domain` (`domain_id`, `created`),
  KEY `idx_voice_order_state` (`state`, `created`),
  KEY `idx_voice_order_job` (`job_uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- A read-only mirror of OTW's number ports (D17). Nothing from the PAF other than the portal's own labels is kept: no ABN, contact, address or
-- carrier account number. timeline_json holds the status history (when, status, note) read from the details page, newest first.
CREATE TABLE IF NOT EXISTS `cloud`.`voice_port` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `carrier_port_id` varchar(20) NOT NULL,
  `list_state` varchar(12) NOT NULL DEFAULT 'active',
  `description` varchar(255) DEFAULT NULL,
  `port_type` varchar(8) DEFAULT NULL,
  `losing_carrier` varchar(64) DEFAULT NULL,
  `numbers` varchar(1024) DEFAULT NULL,
  `status` varchar(64) DEFAULT NULL,
  `status_changed` datetime DEFAULT NULL,
  `carrier_updated` varchar(19) DEFAULT NULL,
  `followup_date` varchar(19) DEFAULT NULL,
  `portdate` varchar(19) DEFAULT NULL,
  `domain_id` bigint unsigned DEFAULT NULL,
  `completion_routing_json` mediumtext DEFAULT NULL,
  `completion_applied` datetime DEFAULT NULL,
  `timeline_json` mediumtext DEFAULT NULL,
  `timeline_read` datetime DEFAULT NULL,
  `first_seen` datetime NOT NULL,
  `last_seen` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_port_uuid` (`uuid`),
  UNIQUE KEY `uk_voice_port_carrier` (`provider_id`, `carrier_port_id`),
  KEY `idx_voice_port_domain` (`domain_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
