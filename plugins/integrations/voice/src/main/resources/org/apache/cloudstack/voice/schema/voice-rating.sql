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

-- Voice rating tables (DESIGN.md sections 1.3, 6.3-6.5, 6.12). Applied idempotently by the core SchemaInstaller.
-- Fork-only, all times UTC, validity windows [valid_from, valid_to). The file is split on a semicolon and whole-line comments are dropped,
-- so: plain statements only, no semicolon inside a literal, and no backslash in a literal (MariaDB would eat it), hence the [0-9] and [(] classes.
-- Deviations from section 1.3: Local is gone (D21), so the category enums omit it and plan_categories defaults to national,mobile;
-- voice_category_rule.category is a varchar because rules also assign the emergency and excluded pseudo categories; child tables carry no uuid.

CREATE TABLE IF NOT EXISTS `cloud`.`voice_offering` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(128) NOT NULL,
  `display_text` varchar(255) DEFAULT NULL,
  `trunk_type` enum('sip','teams_dr','teams_oc') NOT NULL DEFAULT 'sip',
  `plan_type` enum('payg','unlimited','allowance') NOT NULL DEFAULT 'payg',
  `plan_categories` varchar(255) NOT NULL DEFAULT 'national,mobile',
  `allowance_minutes` int DEFAULT NULL,
  `state` enum('active','inactive') NOT NULL DEFAULT 'active',
  `used` tinyint NOT NULL DEFAULT 0,
  `created` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_offering_uuid` (`uuid`),
  KEY `idx_voice_offering_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_offering_rate` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `offering_id` bigint unsigned NOT NULL,
  `category` enum('national','mobile','13','1300','1800','operator','international') NOT NULL,
  `mode` enum('rate','markup') NOT NULL DEFAULT 'rate',
  `flagfall_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `inbound_per_min_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `outbound_per_min_ex` decimal(14,6) NOT NULL DEFAULT 0,
  `markup_multiplier` decimal(10,4) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_offering_rate` (`offering_id`, `category`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_offering_did_price` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `offering_id` bigint unsigned NOT NULL,
  `did_type` enum('fnn','fnn_10','fnn_100','13','1300','1800','mobile') NOT NULL,
  `monthly_ex` decimal(14,6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_offering_did_price` (`offering_id`, `did_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_offering_domain` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `offering_id` bigint unsigned NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_offering_domain` (`offering_id`, `domain_id`),
  KEY `idx_voice_offering_domain_domain` (`domain_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_trunk_offering` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `trunk_id` bigint unsigned NOT NULL,
  `offering_id` bigint unsigned NOT NULL,
  `valid_from` datetime NOT NULL,
  `valid_to` datetime DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `reason` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_voice_trunk_offering_trunk` (`trunk_id`, `valid_from`),
  KEY `idx_voice_trunk_offering_offering` (`offering_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`voice_category_rule` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `priority` int NOT NULL,
  `direction` enum('in','out') DEFAULT NULL,
  `rateplan_regex` varchar(255) DEFAULT NULL,
  `destination_regex` varchar(255) DEFAULT NULL,
  `source_regex` varchar(255) DEFAULT NULL,
  `category` varchar(16) NOT NULL,
  `description` varchar(255) DEFAULT NULL,
  `enabled` tinyint NOT NULL DEFAULT 1,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voice_category_rule_uuid` (`uuid`),
  KEY `idx_voice_category_rule_priority` (`priority`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Seed: category rules (DESIGN 6.4, invoice 860064). Rule 1 (unanswered or zero seconds) is built into the engine. Only when the table is empty,
-- so an admin who edits or deletes a rule is not overruled at the next start.
INSERT INTO `cloud`.`voice_category_rule` (`uuid`, `priority`, `direction`, `rateplan_regex`, `destination_regex`, `source_regex`, `category`, `description`)
SELECT UUID(), s.priority, s.direction, s.rateplan_regex, s.destination_regex, s.source_regex, s.category, s.description FROM (
  SELECT 20 AS priority, 'out' AS direction, NULL AS rateplan_regex, '^61(000|112|106)' AS destination_regex, NULL AS source_regex, 'emergency' AS category, 'Emergency numbers are never charged' AS description
  UNION ALL SELECT 30, 'out', NULL, '^(?!61)[0-9]+$', NULL, 'international', 'Outbound to a destination outside +61'
  UNION ALL SELECT 40, 'out', '^13/1300 Number$', '^611300', NULL, '1300', '1300 numbers'
  UNION ALL SELECT 50, 'out', '^13/1300 Number$', '^6113[0-9]{4}$', NULL, '13', '13 numbers: OTW combines 13 and 1300, told apart by length'
  UNION ALL SELECT 60, 'out', '^1800 Number$', NULL, NULL, '1800', '1800 numbers'
  UNION ALL SELECT 70, 'out', '^Mobile$', NULL, NULL, 'mobile', 'Mobile'
  UNION ALL SELECT 80, 'out', '^National$', NULL, NULL, 'national', 'National landline'
  UNION ALL SELECT 90, 'out', NULL, '^6112[0-9]{1,4}$', NULL, 'operator', 'Operator, directory and 12xx services (prefix guess, no call seen yet)'
  UNION ALL SELECT 100, 'in', '^1300 Inbound$', '^611300', NULL, '1300', 'Inbound 1300'
  UNION ALL SELECT 110, 'in', '^1300 Inbound$', '^6113[0-9]{4}$', NULL, '13', 'Inbound 13'
  UNION ALL SELECT 120, 'in', '^1800 Inbound [(](mob|nat)[)]$', NULL, NULL, '1800', 'Inbound 1800'
  UNION ALL SELECT 130, 'in', '^$', NULL, '^61[45]', 'mobile', 'Inbound with no rateplan from an Australian mobile'
  UNION ALL SELECT 140, 'in', '^$', NULL, '^61[2378]', 'national', 'Inbound with no rateplan from an Australian landline'
  UNION ALL SELECT 150, 'in', '^$', NULL, '^(?!61)[0-9]{6,}$', 'international', 'Inbound with no rateplan from a number outside +61'
  UNION ALL SELECT 160, 'in', '^$', NULL, NULL, 'national', 'Inbound with no rateplan from a withheld or short caller'
) s WHERE NOT EXISTS (SELECT 1 FROM `cloud`.`voice_category_rule`);

-- Seed: the launch offerings (DESIGN 6.12, D23, all ex GST). Draft until a trunk references them. Only when no offering has ever existed.
INSERT INTO `cloud`.`voice_offering` (`uuid`, `name`, `display_text`, `trunk_type`, `plan_type`, `plan_categories`, `allowance_minutes`, `state`, `used`, `created`)
SELECT UUID(), s.name, s.display_text, 'sip', s.plan_type, s.plan_categories, NULL, 'active', 0, UTC_TIMESTAMP() FROM (
  SELECT 'PAYG' AS name, 'Pay as you go: every call charged per second' AS display_text, 'payg' AS plan_type, 'national,mobile' AS plan_categories
  UNION ALL SELECT 'Unlimited', 'Unlimited National, Mobile, 13, 1300 and 1800 outbound', 'unlimited', 'national,mobile,13,1300,1800'
) s WHERE NOT EXISTS (SELECT 1 FROM `cloud`.`voice_offering`);

INSERT INTO `cloud`.`voice_offering_rate` (`offering_id`, `category`, `mode`, `flagfall_ex`, `inbound_per_min_ex`, `outbound_per_min_ex`, `markup_multiplier`)
SELECT o.id, r.category, r.mode, 0, r.inbound_per_min_ex, IF(o.name = 'PAYG', r.payg_out, r.unlimited_out), r.markup_multiplier FROM `cloud`.`voice_offering` o JOIN (
  SELECT 'national' AS category, 'rate' AS mode, 0.0 AS inbound_per_min_ex, 0.07 AS payg_out, 0.0 AS unlimited_out, NULL AS markup_multiplier
  UNION ALL SELECT 'mobile', 'rate', 0.0, 0.07, 0.0, NULL
  UNION ALL SELECT '13', 'rate', 0.07, 0.07, 0.0, NULL
  UNION ALL SELECT '1300', 'rate', 0.07, 0.07, 0.0, NULL
  UNION ALL SELECT '1800', 'rate', 0.07, 0.0, 0.0, NULL
  UNION ALL SELECT 'operator', 'markup', 0.0, 0.0, 0.0, 1.0
  UNION ALL SELECT 'international', 'markup', 0.0, 0.0, 0.0, 2.0
) r WHERE o.name IN ('PAYG', 'Unlimited') AND o.removed IS NULL AND NOT EXISTS (SELECT 1 FROM `cloud`.`voice_offering_rate` x WHERE x.offering_id = o.id);

INSERT INTO `cloud`.`voice_offering_did_price` (`offering_id`, `did_type`, `monthly_ex`)
SELECT o.id, p.did_type, p.monthly_ex FROM `cloud`.`voice_offering` o JOIN (
  SELECT 'fnn' AS did_type, 1.0 AS monthly_ex
  UNION ALL SELECT 'fnn_10', 10.0
  UNION ALL SELECT 'fnn_100', 100.0
  UNION ALL SELECT '1300', 10.0
  UNION ALL SELECT '1800', 10.0
  UNION ALL SELECT '13', 800.0
) p WHERE o.name IN ('PAYG', 'Unlimited') AND o.removed IS NULL AND NOT EXISTS (SELECT 1 FROM `cloud`.`voice_offering_did_price` x WHERE x.offering_id = o.id);
