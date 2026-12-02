-- Licensing windows lane tables (DESIGN 4.2, 4.4). Applied idempotently by the core SchemaInstaller after spla-core.sql.
-- Same installer rules as spla-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon in a literal or a comment.
-- Validity windows are [valid_from, valid_to): valid_to is the first day the row no longer applies. Rows are ended or withdrawn, never edited.

CREATE TABLE IF NOT EXISTS `cloud`.`spla_vm_class` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `vm_id` bigint unsigned NOT NULL,
  `os_class` varchar(16) NOT NULL,
  `reason` varchar(512) NOT NULL,
  `valid_from` date NOT NULL,
  `valid_to` date DEFAULT NULL,
  `created` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `ended_by` bigint unsigned DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_vm_class_uuid` (`uuid`),
  KEY `idx_spla_vm_class_vm` (`vm_id`, `valid_from`),
  KEY `idx_spla_vm_class_window` (`valid_from`, `valid_to`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_host` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `host_id` bigint unsigned NOT NULL,
  `sockets` int NOT NULL,
  `cores_per_socket` int NOT NULL,
  `edition` varchar(8) NOT NULL DEFAULT 'none',
  `note` varchar(512) DEFAULT NULL,
  `valid_from` date NOT NULL,
  `valid_to` date DEFAULT NULL,
  `created` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `ended_by` bigint unsigned DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_host_uuid` (`uuid`),
  KEY `idx_spla_host_host` (`host_id`, `valid_from`),
  KEY `idx_spla_host_window` (`valid_from`, `valid_to`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
