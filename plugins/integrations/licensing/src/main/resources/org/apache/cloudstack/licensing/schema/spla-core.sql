-- Licensing (SPLA) core tables. Applied idempotently by the core SchemaInstaller at start-up.
-- Fork-only: not wired into the CloudStack upgrade path. All instants are UTC. A "day" is a GMT calendar date.
-- Validity windows are [valid_from, valid_to): valid_to is the first day the row no longer applies.
-- Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every statement a plain
-- CREATE TABLE IF NOT EXISTS with no semicolon inside a literal or a comment. Columns added later go through addColumnIfMissing.

CREATE TABLE IF NOT EXISTS `cloud`.`spla_product` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `product_key` varchar(64) NOT NULL,
  `version` int NOT NULL DEFAULT 1,
  `name` varchar(128) NOT NULL,
  `family` varchar(16) NOT NULL,
  `spla_part_number` varchar(64) DEFAULT NULL,
  `spla_description` varchar(255) DEFAULT NULL,
  `unit` varchar(16) NOT NULL,
  `basis` varchar(16) NOT NULL,
  `assign_scope` varchar(128) NOT NULL,
  `edition` varchar(8) DEFAULT NULL,
  `min_per_vm` int DEFAULT NULL,
  `min_per_processor` int DEFAULT NULL,
  `min_per_host` int DEFAULT NULL,
  `pack_size` int DEFAULT NULL,
  `oses_per_set` int DEFAULT NULL,
  `vm_state_basis` varchar(16) NOT NULL DEFAULT 'allocated',
  `day_weighting` varchar(8) NOT NULL DEFAULT 'none',
  `report_basis` varchar(16) NOT NULL DEFAULT 'any_day',
  `billing_basis` varchar(16) DEFAULT NULL,
  `implies_key` varchar(64) DEFAULT NULL,
  `reportable` tinyint NOT NULL DEFAULT 0,
  `billable` tinyint NOT NULL DEFAULT 0,
  `meter_key` varchar(64) DEFAULT NULL,
  `meter_divisor` int NOT NULL DEFAULT 1,
  `valid_from` date NOT NULL,
  `valid_to` date DEFAULT NULL,
  `state` varchar(8) NOT NULL DEFAULT 'active',
  `created` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_product_uuid` (`uuid`),
  UNIQUE KEY `uk_spla_product_version` (`product_key`, `version`),
  KEY `idx_spla_product_window` (`product_key`, `valid_from`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_assignment` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `product_key` varchar(64) NOT NULL,
  `scope` varchar(8) NOT NULL,
  `vm_id` bigint unsigned DEFAULT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `quantity` decimal(12,2) DEFAULT NULL,
  `report` tinyint NOT NULL DEFAULT 1,
  `bill` tinyint NOT NULL DEFAULT 1,
  `reason` varchar(16) NOT NULL DEFAULT 'declared',
  `agreement_ref` varchar(128) DEFAULT NULL,
  `sa_end_date` date DEFAULT NULL,
  `note` varchar(512) DEFAULT NULL,
  `valid_from` date NOT NULL,
  `valid_to` date DEFAULT NULL,
  `created` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `ended_by` bigint unsigned DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_assignment_uuid` (`uuid`),
  KEY `idx_spla_assignment_product` (`product_key`, `valid_from`),
  KEY `idx_spla_assignment_domain` (`domain_id`, `valid_from`),
  KEY `idx_spla_assignment_vm` (`vm_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_vm_day` (
  `day` date NOT NULL,
  `vm_id` bigint unsigned NOT NULL,
  `vm_uuid` varchar(40) NOT NULL,
  `vm_name` varchar(255) DEFAULT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `account_id` bigint unsigned DEFAULT NULL,
  `guest_os_id` bigint unsigned DEFAULT NULL,
  `os_class` varchar(16) NOT NULL DEFAULT 'unknown',
  `os_source` varchar(32) DEFAULT NULL,
  `exempt_reason` varchar(64) DEFAULT NULL,
  `vcpu` int DEFAULT NULL,
  `vcpu_source` varchar(16) NOT NULL DEFAULT 'unknown',
  `samples` int NOT NULL DEFAULT 0,
  `running_samples` int NOT NULL DEFAULT 0,
  `hours` int NOT NULL DEFAULT 0,
  `gap` tinyint NOT NULL DEFAULT 0,
  `first_sample` datetime NOT NULL,
  `last_sample` datetime NOT NULL,
  `state_at_last` varchar(32) DEFAULT NULL,
  PRIMARY KEY (`day`, `vm_id`),
  KEY `idx_spla_vm_day_domain` (`domain_id`, `day`),
  KEY `idx_spla_vm_day_vm` (`vm_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_vm_host_day` (
  `day` date NOT NULL,
  `vm_id` bigint unsigned NOT NULL,
  `host_id` bigint unsigned NOT NULL,
  `samples` int NOT NULL DEFAULT 0,
  `last_sample` datetime NOT NULL,
  PRIMARY KEY (`day`, `vm_id`, `host_id`),
  KEY `idx_spla_vm_host_day_host` (`host_id`, `day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_unit_day` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `day` date NOT NULL,
  `product_key` varchar(64) NOT NULL,
  `product_version` int NOT NULL,
  `domain_id` bigint unsigned DEFAULT NULL,
  `unit_kind` varchar(12) NOT NULL,
  `unit_id` bigint unsigned NOT NULL DEFAULT 0,
  `unit_label` varchar(255) DEFAULT NULL,
  `quantity` decimal(14,4) NOT NULL DEFAULT 0,
  `report_qty` decimal(14,4) NOT NULL DEFAULT 0,
  `bill_qty` decimal(14,4) NOT NULL DEFAULT 0,
  `exceptions_json` varchar(2048) DEFAULT NULL,
  `detail_json` text DEFAULT NULL,
  `evaluated` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_spla_unit_day_product` (`day`, `product_key`),
  KEY `idx_spla_unit_day_domain` (`domain_id`, `day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_domain_day` (
  `day` date NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `product_key` varchar(64) NOT NULL,
  `product_version` int NOT NULL,
  `quantity` decimal(14,4) NOT NULL DEFAULT 0,
  `unit_count` int NOT NULL DEFAULT 0,
  `report_qty` decimal(14,4) NOT NULL DEFAULT 0,
  `bill_qty` decimal(14,4) NOT NULL DEFAULT 0,
  `exceptions_json` varchar(2048) DEFAULT NULL,
  `evaluated` datetime NOT NULL,
  PRIMARY KEY (`day`, `domain_id`, `product_key`),
  KEY `idx_spla_domain_day_domain` (`domain_id`, `day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_day` (
  `day` date NOT NULL,
  `closed` tinyint NOT NULL DEFAULT 0,
  `gap_filled` tinyint NOT NULL DEFAULT 0,
  `vm_count` int NOT NULL DEFAULT 0,
  `unit_count` int NOT NULL DEFAULT 0,
  `evaluated` datetime NOT NULL,
  PRIMARY KEY (`day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_history` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `resource_type` varchar(32) NOT NULL,
  `resource_uuid` varchar(64) NOT NULL,
  `event_type` varchar(64) NOT NULL,
  `description` varchar(1024) DEFAULT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_history_uuid` (`uuid`),
  KEY `idx_spla_history_resource` (`resource_type`, `resource_uuid`, `created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
