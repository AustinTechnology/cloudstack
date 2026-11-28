-- Licensed to the Apache Software Foundation (ASF) under one or more contributor license agreements.
-- Isolated plugin schema. Apply once during plugin installation; intentionally not part of upstream upgrades.
CREATE TABLE IF NOT EXISTS `hvmig_source` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `name` varchar(255) NOT NULL,
  `cluster_name` varchar(255) NOT NULL,
  `cluster_uuid` varchar(40) DEFAULT NULL,
  `seed_hosts` text NOT NULL,
  `transport` varchar(32) NOT NULL DEFAULT 'NTLM',
  `tls_verify` tinyint(1) NOT NULL DEFAULT 1,
  `trust_profile` varchar(64) NOT NULL,
  `credential_ref` varchar(255) NOT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `i_hvmig_source__uuid` (`uuid`), UNIQUE KEY `i_hvmig_source__name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS `hvmig_node_access` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `cluster_uuid` varchar(40) NOT NULL,
  `name` varchar(255) NOT NULL,
  `ssh_user` varchar(128) NOT NULL,
  `credential_ref` varchar(255) NOT NULL,
  `engine_sha256` char(64) NOT NULL,
  `pinned_host_keys` mediumtext NOT NULL,
  `public_key` text NOT NULL,
  `management_ips` text NOT NULL,
  `created` datetime NOT NULL,
  `removed` datetime DEFAULT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `i_hvmig_node__uuid` (`uuid`), UNIQUE KEY `i_hvmig_node__cluster` (`cluster_uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS `hvmig_job` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `uuid` varchar(40) NOT NULL,
  `engine_job_id` varchar(64) NOT NULL,
  `source_id` bigint unsigned NOT NULL,
  `node_id` bigint unsigned NOT NULL,
  `source_vm_guid` varchar(128) NOT NULL,
  `cloudstack_vm_id` bigint unsigned DEFAULT NULL,
  `target_cluster_uuid` varchar(40) NOT NULL,
  `target_node` varchar(255) NOT NULL,
  `target_vmid` int unsigned DEFAULT NULL,
  `phase` varchar(64) NOT NULL,
  `pending_decision` varchar(128) DEFAULT NULL,
  `revision` bigint unsigned NOT NULL DEFAULT 0,
  `pending_record_op` varchar(16) DEFAULT NULL,
  `plan_json` mediumtext DEFAULT NULL,
  `archived` tinyint(1) NOT NULL DEFAULT 0,
  `created_by` varchar(255) NOT NULL,
  `created` datetime NOT NULL,
  `updated` datetime NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `i_hvmig_job__uuid` (`uuid`), UNIQUE KEY `i_hvmig_job__engine` (`node_id`,`engine_job_id`), KEY `i_hvmig_job__active` (`archived`,`updated`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS `hvmig_job_event` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `job_id` bigint unsigned NOT NULL,
  `event_type` varchar(64) NOT NULL,
  `description` text NOT NULL,
  `username` varchar(255) NOT NULL,
  `created` datetime NOT NULL,
  PRIMARY KEY (`id`), KEY `i_hvmig_event__job_time` (`job_id`,`created`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

-- Upgrade an existing plugin schema as well as a fresh install (MariaDB).
ALTER TABLE hvmig_job ADD COLUMN IF NOT EXISTS worker_status varchar(24) DEFAULT NULL,
  ADD COLUMN IF NOT EXISTS requires_hold tinyint(1) NOT NULL DEFAULT 0;

-- Bind unmanaged VHD identities to an authoritative source pool (no caller-provided tier).
CREATE TABLE IF NOT EXISTS hvmig_source_disk_pool (
  source_uuid varchar(40) NOT NULL, vm_guid varchar(40) NOT NULL, vhd_guid varchar(40) NOT NULL,
  pool_uuid varchar(40) NOT NULL, PRIMARY KEY(source_uuid,vm_guid,vhd_guid)
) ENGINE=InnoDB;

-- A lost create reply must not permit a second journal, even through another enrollment.
CREATE TABLE IF NOT EXISTS hvmig_create_claim (
  vm_guid varchar(40) NOT NULL PRIMARY KEY, job_uuid varchar(40) NOT NULL UNIQUE
) ENGINE=InnoDB;

-- Operator-owned mappings. A provider storage ID is not a CloudStack pool display name.
CREATE TABLE IF NOT EXISTS hvmig_tier_catalog (
  tag_id bigint unsigned NOT NULL PRIMARY KEY,
  tier enum('STANDARD_SSD','PREMIUM_HDD','STANDARD_HDD') NOT NULL
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS hvmig_pool_binding (
  pool_uuid varchar(40) NOT NULL PRIMARY KEY,
  node_access_uuid varchar(40) NOT NULL,
  storage_id varchar(128) NOT NULL,
  UNIQUE KEY hvmig_pool_engine (node_access_uuid,storage_id)
) ENGINE=InnoDB;
