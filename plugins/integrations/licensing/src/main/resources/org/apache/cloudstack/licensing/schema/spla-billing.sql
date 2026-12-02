-- Licensing billing lane tables (DESIGN 9.2). Owned by the billing lane. Same installer rules as spla-core.sql: plain CREATE TABLE IF NOT EXISTS statements,
-- no semicolon in a literal or a comment. One row per snapshot, domain and meter. state is previewed, applied or superseded. quantity is after the meter divisor,
-- raw_quantity before it. The report lane's FrozenPeriods reads period_key, meter_key and state, so keep them.

CREATE TABLE IF NOT EXISTS `cloud`.`spla_bill_snapshot` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `snapshot_key` varchar(64) NOT NULL,
  `period_key` varchar(16) NOT NULL,
  `domain_id` bigint unsigned NOT NULL,
  `meter_key` varchar(64) NOT NULL,
  `quantity` decimal(14,4) NOT NULL,
  `raw_quantity` decimal(14,4) NOT NULL,
  `state` varchar(12) NOT NULL DEFAULT 'previewed',
  `created` datetime NOT NULL,
  `applied` datetime DEFAULT NULL,
  `run_uuid` varchar(40) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_spla_bill_snapshot_row` (`snapshot_key`, `domain_id`, `meter_key`),
  KEY `idx_spla_bill_snapshot_period` (`period_key`, `state`),
  KEY `idx_spla_bill_snapshot_meter` (`meter_key`, `state`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
