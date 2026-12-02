-- Licensing (SPLA) report lane tables. Applied idempotently by the core SchemaInstaller at start-up (after spla-core.sql).
-- Same installer rules as spla-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon inside a literal or a comment.
-- A report row is unique per Halo period. Lines of a draft are rebuilt on every generate; a final report is never touched again.
CREATE TABLE IF NOT EXISTS `cloud`.`spla_report` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `period_key` varchar(16) NOT NULL,
  `period_from` date NOT NULL,
  `period_to` date NOT NULL,
  `state` varchar(8) NOT NULL DEFAULT 'draft',
  `generated` datetime NOT NULL,
  `generated_by` bigint unsigned DEFAULT NULL,
  `finalised` datetime DEFAULT NULL,
  `finalised_by` bigint unsigned DEFAULT NULL,
  `catalogue_versions_json` text DEFAULT NULL,
  `exceptions_json` mediumtext DEFAULT NULL,
  `export_sha256` varchar(64) DEFAULT NULL,
  `export_zip` mediumblob DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_report_uuid` (`uuid`),
  UNIQUE KEY `uk_spla_report_period` (`period_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_report_line` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `report_id` bigint unsigned NOT NULL,
  `section` varchar(16) NOT NULL,
  `product_key` varchar(64) NOT NULL,
  `product_version` int NOT NULL DEFAULT 0,
  `product_name` varchar(128) DEFAULT NULL,
  `part_number` varchar(64) DEFAULT NULL,
  `unit` varchar(16) DEFAULT NULL,
  `halo_client_id` bigint DEFAULT NULL,
  `client_name` varchar(255) DEFAULT NULL,
  `domain_ids` varchar(255) DEFAULT NULL,
  `quantity` decimal(14,4) NOT NULL DEFAULT 0,
  `vm_count` int NOT NULL DEFAULT 0,
  `basis_note` varchar(512) DEFAULT NULL,
  `adjusts_period` varchar(16) DEFAULT NULL,
  `detail` varchar(1024) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_spla_report_line_report` (`report_id`, `section`, `product_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_report_adjustment` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `period_key` varchar(16) NOT NULL,
  `adjusts_period` varchar(16) NOT NULL,
  `product_key` varchar(64) NOT NULL,
  `domain_id` bigint unsigned DEFAULT NULL,
  `quantity` decimal(14,4) NOT NULL,
  `reason` varchar(512) NOT NULL,
  `created` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_report_adjustment_uuid` (`uuid`),
  KEY `idx_spla_report_adjustment_period` (`period_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
