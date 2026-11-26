-- Site Connections tables. Applied idempotently by SiteConnectionManagerImpl at start-up
-- (fork-only; not wired into the CloudStack upgrade path). Times are UTC.
CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_provider` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(255) NOT NULL,
  `provider_type` varchar(32) NOT NULL,
  `url` varchar(255) NOT NULL,
  `username` varchar(255) DEFAULT NULL,
  `password` varchar(1024) DEFAULT NULL,
  `enabled` tinyint(1) NOT NULL DEFAULT 1,
  `last_sync` datetime DEFAULT NULL,
  `last_sync_result` varchar(1024) DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_site_connection_provider__uuid` (`uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`site_connection` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `provider_id` bigint unsigned NOT NULL,
  `external_id` varchar(64) NOT NULL,
  `name` varchar(512) DEFAULT NULL,
  `connection_type` varchar(16) NOT NULL,
  `access_type` varchar(32) DEFAULT NULL,
  `technology` varchar(32) DEFAULT NULL,
  `status` varchar(32) DEFAULT NULL,
  `plan_name` varchar(255) DEFAULT NULL,
  `speed_down` int DEFAULT NULL,
  `speed_up` int DEFAULT NULL,
  `service_identifier` varchar(64) DEFAULT NULL,
  `location_id` varchar(32) DEFAULT NULL,
  `address` varchar(512) DEFAULT NULL,
  `tags` varchar(1024) DEFAULT NULL,
  `ip_addresses` varchar(1024) DEFAULT NULL,
  `details` mediumtext,
  `domain_id` bigint unsigned DEFAULT NULL,
  `assignment` varchar(16) NOT NULL DEFAULT 'NONE',
  `assignment_note` varchar(512) DEFAULT NULL,
  `last_synced` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_site_connection__uuid` (`uuid`),
  UNIQUE KEY `uc_site_connection__provider_external` (`provider_id`, `external_id`),
  KEY `i_site_connection__domain_id` (`domain_id`),
  KEY `i_site_connection__location_id` (`location_id`),
  CONSTRAINT `fk_site_connection__provider_id` FOREIGN KEY (`provider_id`) REFERENCES `site_connection_provider` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_job` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `connection_id` bigint unsigned NOT NULL,
  `action` varchar(64) NOT NULL,
  `action_name` varchar(128) DEFAULT NULL,
  `external_ref` varchar(64) DEFAULT NULL,
  `state` varchar(32) NOT NULL,
  `result` varchar(64) DEFAULT NULL,
  `output` mediumtext,
  `user_id` bigint unsigned DEFAULT NULL,
  `account_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `completed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_site_connection_job__uuid` (`uuid`),
  KEY `i_site_connection_job__connection_id` (`connection_id`),
  CONSTRAINT `fk_site_connection_job__connection_id` FOREIGN KEY (`connection_id`) REFERENCES `site_connection` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Live state per connection (Carbon session check + ICMP reachability).
CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_state` (
  `connection_id` bigint unsigned NOT NULL,
  `state` varchar(16) NOT NULL DEFAULT 'Unknown',
  `state_reason` varchar(512) DEFAULT NULL,
  `state_changed` datetime DEFAULT NULL,
  `session_connected` tinyint(1) DEFAULT NULL,
  `last_session_check` datetime DEFAULT NULL,
  `last_connected` datetime DEFAULT NULL,
  `ping_target` varchar(64) DEFAULT NULL,
  `ping_ok` tinyint(1) DEFAULT NULL,
  `ping_rtt_ms` double DEFAULT NULL,
  `ping_failures` int NOT NULL DEFAULT 0,
  `last_ping` datetime DEFAULT NULL,
  `last_ping_ok` datetime DEFAULT NULL,
  `prefer_ping` tinyint(1) NOT NULL DEFAULT 0,
  `last_outage_check` datetime DEFAULT NULL,
  `last_usage_check` datetime DEFAULT NULL,
  PRIMARY KEY (`connection_id`),
  CONSTRAINT `fk_site_connection_state__connection_id` FOREIGN KEY (`connection_id`) REFERENCES `site_connection` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Time series: ping latency/loss, DSL sync, attainable rate, noise margin, attenuation.
CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_sample` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `connection_id` bigint unsigned NOT NULL,
  `ts` datetime NOT NULL,
  `metric` varchar(32) NOT NULL,
  `value` double DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `i_site_connection_sample__conn_metric_ts` (`connection_id`, `metric`, `ts`),
  KEY `i_site_connection_sample__ts` (`ts`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Daily carrier-reported usage in bytes.
CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_usage` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `connection_id` bigint unsigned NOT NULL,
  `day` date NOT NULL,
  `download` bigint DEFAULT NULL,
  `upload` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_site_connection_usage__conn_day` (`connection_id`, `day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Recurring diagnostics (minimum interval one hour).
CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_schedule` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `connection_id` bigint unsigned NOT NULL,
  `action` varchar(64) NOT NULL,
  `interval_hours` int NOT NULL,
  `enabled` tinyint(1) NOT NULL DEFAULT 1,
  `next_run` datetime NOT NULL,
  `last_run` datetime DEFAULT NULL,
  `last_job_id` bigint unsigned DEFAULT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  `account_id` bigint unsigned DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_site_connection_schedule__uuid` (`uuid`),
  KEY `i_site_connection_schedule__next_run` (`next_run`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Carrier outages and scheduled maintenance per connection.
CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_maintenance` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `connection_id` bigint unsigned NOT NULL,
  `external_key` varchar(255) NOT NULL,
  `kind` varchar(32) NOT NULL,
  `title` varchar(255) DEFAULT NULL,
  `summary` varchar(2048) DEFAULT NULL,
  `status` varchar(64) DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `notified` datetime DEFAULT NULL,
  `last_seen` datetime DEFAULT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uc_site_connection_maintenance__uuid` (`uuid`),
  UNIQUE KEY `uc_site_connection_maintenance__conn_key` (`connection_id`, `external_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- History of a connection: state changes, carrier-side changes, plan/cancel requests, diagnostics, schedules, maintenance.
CREATE TABLE IF NOT EXISTS `cloud`.`site_connection_event` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `connection_id` bigint unsigned NOT NULL,
  `ts` datetime NOT NULL,
  `type` varchar(32) NOT NULL,
  `description` varchar(1024) NOT NULL,
  `user_id` bigint unsigned DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `i_site_connection_event__conn_ts` (`connection_id`, `ts`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
