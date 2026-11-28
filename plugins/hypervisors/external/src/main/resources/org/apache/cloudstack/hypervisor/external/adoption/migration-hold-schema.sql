-- Plugin-owned and idempotent: applied at start of ExternalMigrationHoldService.
-- A hold has no lease or expiry. Only a verified rollback or a completed rehome releases it.
CREATE TABLE IF NOT EXISTS external_vm_migration_holds (
 vm_id BIGINT UNSIGNED NOT NULL,
 vm_uuid VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 job_uuid VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 original_ha BOOLEAN NOT NULL,
 phase VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 binding_json MEDIUMTEXT NOT NULL,
 rehome_json MEDIUMTEXT NULL,
 created_at DATETIME(6) NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 PRIMARY KEY (vm_id),
 UNIQUE KEY uq_external_vm_migration_hold_job (job_uuid)
) ENGINE=InnoDB;
-- Plan-time ownership guard for a source VM that CloudStack does not own: native adoption refuses the identity.
CREATE TABLE IF NOT EXISTS external_migration_source_guards (
 provider_cluster VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 provider_vmid VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 job_uuid VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY (provider_cluster, provider_vmid),
 KEY k_external_migration_guard_job (job_uuid)
) ENGINE=InnoDB;
