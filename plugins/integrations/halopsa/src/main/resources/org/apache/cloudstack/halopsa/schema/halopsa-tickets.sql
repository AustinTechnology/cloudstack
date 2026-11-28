-- HaloPSA tickets and alerting tables (DESIGN.md section 2.4). Applied idempotently by the core SchemaInstaller after halopsa-core.sql.
-- Installer rules: the file is split on a semicolon and whole-line comments are dropped, so keep every statement a plain
-- CREATE TABLE IF NOT EXISTS, with no trailing comments and no semicolons inside strings or comments.
-- No foreign keys to core CloudStack tables: CloudStack objects are referenced by uuid. All times are UTC.

CREATE TABLE IF NOT EXISTS `cloud`.`halo_alert_rule` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(128) NOT NULL,
  `priority_order` int NOT NULL DEFAULT 100,
  `source` enum('alert','event','vm_state','plugin') NOT NULL DEFAULT 'alert',
  `match_json` varchar(4000) DEFAULT NULL,
  `client_resolution` enum('resource','domain','internal') NOT NULL DEFAULT 'internal',
  `halo_ticket_type_id` int NOT NULL DEFAULT 27,
  `halo_sla_id` int DEFAULT NULL,
  `halo_priority_id` int DEFAULT NULL,
  `halo_team` varchar(128) DEFAULT NULL,
  `customer_visible` tinyint NOT NULL DEFAULT 0,
  `recovery_json` varchar(2000) DEFAULT NULL,
  `auto_resolve` tinyint NOT NULL DEFAULT 1,
  `resolve_status_id` int NOT NULL DEFAULT 9,
  `correlate_window_s` int NOT NULL DEFAULT 86400,
  `reoccur_note_interval_s` int NOT NULL DEFAULT 3600,
  `enabled` tinyint NOT NULL DEFAULT 1,
  `note` varchar(512) DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_alert_rule_uuid` (`uuid`),
  KEY `idx_halo_alert_rule_order` (`priority_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_ticket_link` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `dedupe_key` varchar(100) NOT NULL,
  `halo_ticket_id` bigint DEFAULT NULL,
  `halo_client_id` bigint NOT NULL,
  `rule_id` bigint unsigned DEFAULT NULL,
  `origin` enum('alert','portal','order','plugin','manual') NOT NULL DEFAULT 'alert',
  `resource_type` varchar(64) DEFAULT NULL,
  `resource_uuid` varchar(64) DEFAULT NULL,
  `customer_visible` tinyint NOT NULL DEFAULT 0,
  `summary` varchar(255) DEFAULT NULL,
  `state` enum('open','resolved_by_plugin','closed_in_halo','expired') NOT NULL DEFAULT 'open',
  `occurrence_count` int NOT NULL DEFAULT 1,
  `first_seen` datetime NOT NULL,
  `last_seen` datetime NOT NULL,
  `last_note` datetime DEFAULT NULL,
  `resolved` datetime DEFAULT NULL,
  `halo_status_id` int DEFAULT NULL,
  `last_polled` datetime DEFAULT NULL,
  `create_attempts` int NOT NULL DEFAULT 0,
  `created_by_user_id` bigint unsigned DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_ticket_link_uuid` (`uuid`),
  KEY `idx_halo_ticket_link_key` (`dedupe_key`, `state`),
  KEY `idx_halo_ticket_link_ticket` (`halo_ticket_id`),
  KEY `idx_halo_ticket_link_client` (`halo_client_id`, `first_seen`),
  KEY `idx_halo_ticket_link_resource` (`resource_type`, `resource_uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_maintenance_window` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `scope` enum('global','zone','pod','cluster','host','domain','resource') NOT NULL,
  `scope_uuid` varchar(64) DEFAULT NULL,
  `starts` datetime NOT NULL,
  `ends` datetime NOT NULL,
  `reason` varchar(512) DEFAULT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_halo_maintenance_window_uuid` (`uuid`),
  KEY `idx_halo_maintenance_window_time` (`starts`, `ends`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_signal` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `source` varchar(16) NOT NULL,
  `source_id` varchar(64) DEFAULT NULL,
  `name` varchar(128) DEFAULT NULL,
  `subject` varchar(255) DEFAULT NULL,
  `dedupe_key` varchar(100) DEFAULT NULL,
  `rule_id` bigint unsigned DEFAULT NULL,
  `outcome` enum('ticketed','correlated','resolved','suppressed_maintenance','suppressed_startup','suppressed_flood','unmatched','unmapped','dry_run') NOT NULL,
  `detail` varchar(512) DEFAULT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_halo_signal_created` (`created`),
  KEY `idx_halo_signal_key` (`dedupe_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`halo_user_link` (
  `cs_user_uuid` varchar(40) NOT NULL,
  `halo_client_id` bigint NOT NULL,
  `halo_user_id` bigint DEFAULT NULL,
  `matched_by` varchar(16) NOT NULL DEFAULT 'email',
  `refreshed` datetime NOT NULL,
  PRIMARY KEY (`cs_user_uuid`, `halo_client_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
