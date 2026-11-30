-- Numbers lane: stand-ins for the CloudStack table and the rating lane's tables that the numbers SQL reads, then a functional smoke of the numbers statements.
-- Run on a disposable MariaDB 10.11 whose database is literally named `cloud`, after voice-core.sql and voice-numbers.sql were applied (twice).
-- Expected values are named in the result labels (expect_N); tools/db_check_numbers.sh runs it and prints the answers.
CREATE TABLE IF NOT EXISTS `cloud`.`domain` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `uuid` varchar(40), `name` varchar(255), `parent` bigint unsigned, `path` varchar(255), `removed` datetime DEFAULT NULL, PRIMARY KEY (`id`)) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS `cloud`.`voice_offering` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `uuid` varchar(40), `name` varchar(128), `trunk_type` varchar(16), `state` varchar(16), `removed` datetime NULL, PRIMARY KEY (`id`), KEY `k_uuid` (`uuid`)) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS `cloud`.`voice_offering_domain` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `offering_id` bigint unsigned, `domain_id` bigint unsigned, PRIMARY KEY (`id`), KEY `k_off` (`offering_id`)) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS `cloud`.`voice_trunk_offering` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `trunk_id` bigint unsigned, `offering_id` bigint unsigned, `valid_from` datetime, `valid_to` datetime NULL, PRIMARY KEY (`id`), KEY `k_trunk` (`trunk_id`, `valid_from`)) ENGINE=InnoDB;
TRUNCATE `cloud`.`domain`; TRUNCATE `cloud`.`voice_trunk`; TRUNCATE `cloud`.`voice_did`; TRUNCATE `cloud`.`voice_did_trunk`; TRUNCATE `cloud`.`voice_dialplan`; TRUNCATE `cloud`.`voice_ipnd_location`; TRUNCATE `cloud`.`voice_callflow`; TRUNCATE `cloud`.`voice_assignment`;
TRUNCATE `cloud`.`voice_offering`; TRUNCATE `cloud`.`voice_offering_domain`; TRUNCATE `cloud`.`voice_trunk_offering`;
INSERT INTO `cloud`.`domain` (id, uuid, name, parent, path) VALUES (1,'d-root','ROOT',NULL,'/'),(7,'d-acme','Acme',1,'/Acme/'),(8,'d-acme-sub','Sub',7,'/Acme/Sub/'),(9,'d-other','Other',1,'/Other/');

-- trunk upsert: the second insert of the same (provider, type, carrier id) updates instead of duplicating; a removed row is revived
INSERT INTO cloud.voice_trunk (uuid, provider_id, type, carrier_id, sip_user, alias, cid_number, subnets, ip_auth, channel_limit, geoip, teams_domain, teams_tenant, parent_sip_user, state, last_seen, created) VALUES ('t1',1,'sip','75778','76778','A','6186','1.2.3.4/32',NULL,4,'AU',NULL,NULL,NULL,'Active',NOW(),NOW()) ON DUPLICATE KEY UPDATE alias = VALUES(alias), cid_number = VALUES(cid_number), subnets = VALUES(subnets), ip_auth = VALUES(ip_auth), channel_limit = VALUES(channel_limit), geoip = VALUES(geoip), teams_domain = VALUES(teams_domain), teams_tenant = VALUES(teams_tenant), parent_sip_user = VALUES(parent_sip_user), state = VALUES(state), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
INSERT INTO cloud.voice_trunk (uuid, provider_id, type, carrier_id, sip_user, alias, cid_number, subnets, ip_auth, channel_limit, geoip, teams_domain, teams_tenant, parent_sip_user, state, last_seen, created) VALUES ('t1b',1,'sip','75778','76778','B','6186','1.2.3.4/32',NULL,6,'AU',NULL,NULL,NULL,'Active',NOW(),NOW()) ON DUPLICATE KEY UPDATE alias = VALUES(alias), cid_number = VALUES(cid_number), subnets = VALUES(subnets), ip_auth = VALUES(ip_auth), channel_limit = VALUES(channel_limit), geoip = VALUES(geoip), teams_domain = VALUES(teams_domain), teams_tenant = VALUES(teams_tenant), parent_sip_user = VALUES(parent_sip_user), state = VALUES(state), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
SELECT 'trunk_rows_expect_1' AS what, COUNT(*) AS n, MAX(alias) AS alias_expect_B, MAX(uuid) AS uuid_expect_t1_kept FROM cloud.voice_trunk;
-- two misses remove it, a sighting revives it
UPDATE cloud.voice_trunk SET miss_count = miss_count + 1 WHERE id = 1 AND removed IS NULL;
UPDATE cloud.voice_trunk SET miss_count = miss_count + 1 WHERE id = 1 AND removed IS NULL;
UPDATE cloud.voice_trunk SET state = 'Removed', removed = NOW() WHERE id = 1;
SELECT 'removed_trunk_hidden_expect_0' AS what, COUNT(*) AS n FROM cloud.voice_trunk WHERE removed IS NULL;
INSERT INTO cloud.voice_trunk (uuid, provider_id, type, carrier_id, sip_user, alias, cid_number, subnets, ip_auth, channel_limit, geoip, teams_domain, teams_tenant, parent_sip_user, state, last_seen, created) VALUES ('t1c',1,'sip','75778','76778','C','6186','1.2.3.4/32',NULL,6,'AU',NULL,NULL,NULL,'Active',NOW(),NOW()) ON DUPLICATE KEY UPDATE alias = VALUES(alias), state = VALUES(state), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
SELECT 'revived_expect_1_Active_C' AS what, COUNT(*) AS n, MAX(state) AS state, MAX(alias) AS alias FROM cloud.voice_trunk WHERE removed IS NULL;

-- a Teams product: sip_user NULL, so the assignment key is the carrier id (core's COALESCE(sip_user, carrier_id))
INSERT INTO cloud.voice_trunk (uuid, provider_id, type, carrier_id, sip_user, state, created, parent_sip_user, channel_limit) VALUES ('t2',1,'teams_dr','P956916P',NULL,'Active',NOW(),'76778',4);
INSERT INTO cloud.voice_assignment (uuid, subject_type, subject_key, shared, domain_id, valid_from, created) VALUES ('a1','trunk','76778',0,7,'2026-01-01',NOW()),('a2','trunk','P956916P',0,8,'2026-01-01',NOW());
SET @now = '2026-12-01 00:00:00';
SELECT 'core_trunks_count_acme_tree_expect_2' AS what, COUNT(*) AS n FROM cloud.voice_assignment a JOIN cloud.voice_trunk t ON a.subject_key = COALESCE(t.sip_user, t.carrier_id) WHERE a.subject_type = 'trunk' AND t.removed IS NULL AND t.state <> 'Removed' AND a.voided IS NULL AND a.valid_from <= @now AND (a.valid_to IS NULL OR a.valid_to > @now) AND a.domain_id IN (SELECT dm.id FROM cloud.domain dm WHERE dm.removed IS NULL AND dm.path LIKE CONCAT((SELECT pm.path FROM cloud.domain pm WHERE pm.id = 7), '%'));

-- DIDs: unique (provider, number); didCovering finds the exact number, else the longest range pattern
INSERT INTO cloud.voice_did (uuid, provider_id, number, range_size, is_range, kind, alias, ipnd_location_id, status, first_destination, last_seen, created) VALUES ('d1',1,'61862884915',1,0,'geographic','api','1234','Active','SIP/76778@sip.netsip.net.au',NOW(),NOW()) ON DUPLICATE KEY UPDATE range_size = VALUES(range_size), is_range = VALUES(is_range), kind = VALUES(kind), alias = VALUES(alias), ipnd_location_id = COALESCE(VALUES(ipnd_location_id), ipnd_location_id), status = VALUES(status), first_destination = VALUES(first_destination), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
INSERT INTO cloud.voice_did (uuid, provider_id, number, range_size, is_range, kind, alias, ipnd_location_id, status, first_destination, last_seen, created) VALUES ('d1b',1,'61862884915',1,0,'geographic','Front desk',NULL,'Active','DIALPLAN/6002',NOW(),NOW()) ON DUPLICATE KEY UPDATE range_size = VALUES(range_size), is_range = VALUES(is_range), kind = VALUES(kind), alias = VALUES(alias), ipnd_location_id = COALESCE(VALUES(ipnd_location_id), ipnd_location_id), status = VALUES(status), first_destination = VALUES(first_destination), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
SELECT 'did_rows_expect_1' AS what, COUNT(*) AS n, MAX(alias) AS alias_expect_Front_desk, MAX(ipnd_location_id) AS ipnd_kept_1234 FROM cloud.voice_did;
INSERT INTO cloud.voice_did (uuid, provider_id, number, range_size, is_range, kind, created) VALUES ('d2',1,'6186170507#',10,1,'geographic',NOW()),('d3',1,'618617050#',100,1,'geographic',NOW());
SELECT 'covering_longest_expect_6186170507#' AS what, number FROM cloud.voice_did WHERE is_range = 1 AND removed IS NULL AND '61861705071' LIKE CONCAT(TRIM(TRAILING '#' FROM number), '%') ORDER BY LENGTH(number) DESC LIMIT 1;
SELECT 'covering_hundred_expect_618617050#' AS what, number FROM cloud.voice_did WHERE is_range = 1 AND removed IS NULL AND '61861705099' LIKE CONCAT(TRIM(TRAILING '#' FROM number), '%') ORDER BY LENGTH(number) DESC LIMIT 1;
SELECT 'no_cover_expect_none' AS what, number FROM cloud.voice_did WHERE is_range = 1 AND removed IS NULL AND '61700000000' LIKE CONCAT(TRIM(TRAILING '#' FROM number), '%') ORDER BY LENGTH(number) DESC LIMIT 1;
SELECT 'dialplan_numbers_expect_61862884915' AS what, number FROM cloud.voice_did WHERE first_destination = 'DIALPLAN/6002' AND removed IS NULL ORDER BY number;

-- the dated rating trunk: first row from the epoch, a change closes it and opens the next; a lookup at an instant finds the one in force
INSERT INTO cloud.voice_did_trunk (did_id, trunk_id, valid_from) VALUES (1, 1, '1970-01-01 00:00:00');
UPDATE cloud.voice_did_trunk SET valid_to = '2026-11-30 00:00:00' WHERE did_id = 1 AND valid_to IS NULL;
INSERT INTO cloud.voice_did_trunk (did_id, trunk_id, valid_from) VALUES (1, NULL, '2026-11-30 00:00:00');
SELECT 'trunk_before_change_expect_1' AS what, trunk_id FROM cloud.voice_did_trunk WHERE did_id = 1 AND valid_from <= '2026-11-15 00:00:00' AND (valid_to IS NULL OR valid_to > '2026-11-15 00:00:00') ORDER BY valid_from DESC LIMIT 1;
SELECT 'trunk_after_change_expect_NULL' AS what, trunk_id FROM cloud.voice_did_trunk WHERE did_id = 1 AND valid_from <= '2026-12-02 00:00:00' AND (valid_to IS NULL OR valid_to > '2026-12-02 00:00:00') ORDER BY valid_from DESC LIMIT 1;
SELECT 'open_row_expect_1' AS what, COUNT(*) AS n FROM cloud.voice_did_trunk WHERE did_id = 1 AND valid_to IS NULL;

-- dialplan, IPND location, call flow upserts are idempotent on (provider, carrier id)
INSERT INTO cloud.voice_dialplan (uuid, provider_id, carrier_id, name, active, last_seen, created) VALUES ('p1',1,'6002','TEST',1,NOW(),NOW()) ON DUPLICATE KEY UPDATE name = VALUES(name), active = VALUES(active), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
INSERT INTO cloud.voice_dialplan (uuid, provider_id, carrier_id, name, active, last_seen, created) VALUES ('p1b',1,'6002','TEST 2',0,NOW(),NOW()) ON DUPLICATE KEY UPDATE name = VALUES(name), active = VALUES(active), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
SELECT 'dialplan_rows_expect_1' AS what, COUNT(*) AS n, MAX(name) AS name_expect_TEST_2, MAX(active) AS active_expect_0, MAX(editable) AS editable_default_1 FROM cloud.voice_dialplan;
INSERT INTO cloud.voice_ipnd_location (uuid, provider_id, carrier_id, name, formatted_address, missing_fields, last_seen, created) VALUES ('l1',1,'101897','Subiaco','x',NULL,NOW(),NOW()) ON DUPLICATE KEY UPDATE name = VALUES(name), formatted_address = VALUES(formatted_address), missing_fields = VALUES(missing_fields), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
INSERT INTO cloud.voice_ipnd_location (uuid, provider_id, carrier_id, name, formatted_address, missing_fields, last_seen, created) VALUES ('l1b',1,'101897','Subiaco 2','x',NULL,NOW(),NOW()) ON DUPLICATE KEY UPDATE name = VALUES(name), formatted_address = VALUES(formatted_address), missing_fields = VALUES(missing_fields), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL;
SELECT 'ipnd_rows_expect_1' AS what, COUNT(*) AS n FROM cloud.voice_ipnd_location;

-- the current offering of a trunk (rating lane tables; stand-ins here) and ending it on delete
INSERT INTO cloud.voice_offering (uuid, name, trunk_type, state) VALUES ('o1','Standard','sip','active');
INSERT INTO cloud.voice_trunk_offering (trunk_id, offering_id, valid_from) VALUES (1, 1, '2026-11-01 00:00:00');
SELECT 'current_offering_expect_Standard' AS what, o.name FROM cloud.voice_trunk_offering t JOIN cloud.voice_offering o ON o.id = t.offering_id WHERE t.trunk_id = 1 AND t.valid_from <= '2026-12-01' AND (t.valid_to IS NULL OR t.valid_to > '2026-12-01') ORDER BY t.valid_from DESC LIMIT 1;
UPDATE cloud.voice_trunk_offering SET valid_to = '2026-12-01 00:00:00' WHERE trunk_id = 1 AND valid_to IS NULL;
SELECT 'ended_offering_not_current_expect_none' AS what, o.name FROM cloud.voice_trunk_offering t JOIN cloud.voice_offering o ON o.id = t.offering_id WHERE t.trunk_id = 1 AND t.valid_from <= '2026-12-02' AND (t.valid_to IS NULL OR t.valid_to > '2026-12-02') LIMIT 1;
-- domain restriction of an offering: a child of a restricted domain may use it, an unrelated domain may not
INSERT INTO cloud.voice_offering_domain (offering_id, domain_id) VALUES (1, 7);
SELECT 'child_domain_allowed_expect_1' AS what, COUNT(*) AS n FROM cloud.voice_offering_domain od JOIN cloud.domain dm ON dm.id = od.domain_id JOIN cloud.domain me ON me.id = 8 WHERE od.offering_id = 1 AND me.path LIKE CONCAT(dm.path, '%');
SELECT 'other_domain_refused_expect_0' AS what, COUNT(*) AS n FROM cloud.voice_offering_domain od JOIN cloud.domain dm ON dm.id = od.domain_id JOIN cloud.domain me ON me.id = 9 WHERE od.offering_id = 1 AND me.path LIKE CONCAT(dm.path, '%');
-- no password column in any numbers table (D14)
SELECT 'password_columns_expect_0' AS what, COUNT(*) AS n FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME IN ('voice_trunk','voice_did','voice_did_trunk','voice_dialplan','voice_ipnd_location','voice_callflow') AND (COLUMN_NAME LIKE '%pass%' OR COLUMN_NAME LIKE '%secret%');
