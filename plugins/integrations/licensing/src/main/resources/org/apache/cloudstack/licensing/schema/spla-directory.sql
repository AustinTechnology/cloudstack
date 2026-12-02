-- Licensing directory lane tables (DESIGN 6.1, 6.2). Owned by the directory lane, applied by SchemaInstaller after core and windows.
-- Same installer rules as spla-core.sql: plain CREATE TABLE IF NOT EXISTS statements, no semicolon in a literal or a comment.
-- Only counts are stored, never user names or object ids of members. An instant is UTC, a day is a GMT calendar date.

CREATE TABLE IF NOT EXISTS `cloud`.`spla_directory_source` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `kind` varchar(16) NOT NULL DEFAULT 'entra',
  `tenant_id` varchar(64) NOT NULL,
  `group_id` varchar(64) NOT NULL,
  `group_name` varchar(255) DEFAULT NULL,
  `product_keys` varchar(255) NOT NULL DEFAULT 'rds.sal',
  `enabled` tinyint NOT NULL DEFAULT 1,
  `created` datetime NOT NULL,
  `created_by` bigint unsigned DEFAULT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_directory_source_uuid` (`uuid`),
  KEY `idx_spla_directory_source_domain` (`domain_id`, `removed`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`spla_user_count` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `source_id` bigint unsigned NOT NULL,
  `day` date NOT NULL,
  `read_at` datetime NOT NULL,
  `status` varchar(8) NOT NULL,
  `count` bigint DEFAULT NULL,
  `error_class` varchar(96) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_user_count_source_day` (`source_id`, `day`),
  KEY `idx_spla_user_count_day` (`day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
