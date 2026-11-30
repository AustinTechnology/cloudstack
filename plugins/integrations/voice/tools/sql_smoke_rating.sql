-- Rating lane smoke (DESIGN 6.3 to 6.5, 6.12). Run on a disposable MariaDB 10.11 named `cloud` after the voice-*.sql files were applied twice.
-- Stand-ins for the CloudStack domain table and the numbers/CDR lane tables the rating statements join (columns from DESIGN 1.3).
CREATE TABLE IF NOT EXISTS `cloud`.`domain` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `uuid` varchar(40), `name` varchar(255), `parent` bigint unsigned, `path` varchar(255), `removed` datetime DEFAULT NULL, PRIMARY KEY (`id`), UNIQUE KEY `uk_domain_uuid` (`uuid`)) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS `cloud`.`voice_trunk` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `uuid` varchar(40), `type` varchar(16), `carrier_id` varchar(64), `sip_user` varchar(32) NULL, `state` varchar(16) DEFAULT 'Active', `removed` datetime NULL, PRIMARY KEY (`id`), UNIQUE KEY `uk_voice_trunk_uuid` (`uuid`)) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS `cloud`.`voice_cdr` (`id` bigint NOT NULL AUTO_INCREMENT, `trunk_id` bigint NULL, `start_utc` datetime, `bill_snapshot_id` bigint NULL, PRIMARY KEY (`id`), KEY `idx_voice_cdr_trunk` (`trunk_id`, `start_utc`)) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS `cloud`.`voice_bill_snapshot` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `domain_id` bigint, `state` varchar(16), `period_from` datetime, `period_to` datetime, PRIMARY KEY (`id`), KEY `idx_voice_bill_snapshot_domain` (`domain_id`, `state`)) ENGINE=InnoDB;
TRUNCATE `cloud`.`domain`;
INSERT INTO `cloud`.`domain` (id, uuid, name, parent, path) VALUES (1,'d-root','ROOT',NULL,'/'),(7,'d-acme','Acme',1,'/Acme/'),(8,'d-acme-sub','Sub',7,'/Acme/Sub/'),(9,'d-other','Other',1,'/Other/');

-- seed: two offerings, 14 rate rows, 8 DID prices, 15 category rules (second schema pass must not have added any)
SELECT 'offerings_expect_2' AS what, COUNT(*) AS n FROM cloud.voice_offering;
SELECT 'rates_expect_14' AS what, COUNT(*) AS n FROM cloud.voice_offering_rate;
SELECT 'did_prices_expect_8' AS what, COUNT(*) AS n FROM cloud.voice_offering_did_price;
SELECT 'rules_expect_15' AS what, COUNT(*) AS n FROM cloud.voice_category_rule;
SELECT 'seed_is_draft_expect_0_0' AS what, MAX(used) AS used, MIN(used) AS min_used FROM cloud.voice_offering;

-- domain restriction (AVAILABLE): public until a domain row exists, then the listed domain and its children only
SET @pay = (SELECT id FROM cloud.voice_offering WHERE name = 'PAYG');
SELECT 'public_to_other_expect_listed0' AS what, (SELECT COUNT(*) FROM cloud.voice_offering_domain WHERE offering_id = @pay) AS listed, (SELECT COUNT(*) FROM cloud.voice_offering_domain od JOIN cloud.domain dom ON dom.id = od.domain_id JOIN cloud.domain t ON t.id = 9 WHERE od.offering_id = @pay AND t.path LIKE CONCAT(dom.path, '%')) AS covered;
INSERT INTO cloud.voice_offering_domain (offering_id, domain_id) VALUES (@pay, 7);
SELECT 'child_of_acme_expect_listed1_covered1' AS what, (SELECT COUNT(*) FROM cloud.voice_offering_domain WHERE offering_id = @pay) AS listed, (SELECT COUNT(*) FROM cloud.voice_offering_domain od JOIN cloud.domain dom ON dom.id = od.domain_id JOIN cloud.domain t ON t.id = 8 WHERE od.offering_id = @pay AND t.path LIKE CONCAT(dom.path, '%')) AS covered;
SELECT 'other_expect_listed1_covered0' AS what, (SELECT COUNT(*) FROM cloud.voice_offering_domain WHERE offering_id = @pay) AS listed, (SELECT COUNT(*) FROM cloud.voice_offering_domain od JOIN cloud.domain dom ON dom.id = od.domain_id JOIN cloud.domain t ON t.id = 9 WHERE od.offering_id = @pay AND t.path LIKE CONCAT(dom.path, '%')) AS covered;
DELETE FROM cloud.voice_offering_domain WHERE offering_id = @pay;

-- dated trunk to offering windows: the one in force at an instant (OFFERING_FOR)
SET @unl = (SELECT id FROM cloud.voice_offering WHERE name = 'Unlimited');
INSERT INTO cloud.voice_trunk_offering (trunk_id, offering_id, valid_from, valid_to, created, reason) VALUES (5, @pay, '2026-11-27 14:00:00', '2026-12-10 00:00:00', NOW(), 'seed'), (5, @unl, '2026-12-10 00:00:00', NULL, NOW(), 'change');
SELECT 'before_change_expect_PAYG' AS what, o.name FROM cloud.voice_trunk_offering t JOIN cloud.voice_offering o ON o.id = t.offering_id WHERE t.trunk_id = 5 AND t.valid_from <= '2026-12-09 23:59:59' AND (t.valid_to IS NULL OR t.valid_to > '2026-12-09 23:59:59') ORDER BY t.valid_from DESC LIMIT 1;
SELECT 'at_change_expect_Unlimited' AS what, o.name FROM cloud.voice_trunk_offering t JOIN cloud.voice_offering o ON o.id = t.offering_id WHERE t.trunk_id = 5 AND t.valid_from <= '2026-12-10 00:00:00' AND (t.valid_to IS NULL OR t.valid_to > '2026-12-10 00:00:00') ORDER BY t.valid_from DESC LIMIT 1;
SELECT 'trunks_on_offerings_expect_Unlimited1' AS what, offering_id, COUNT(DISTINCT trunk_id) AS n FROM cloud.voice_trunk_offering WHERE valid_from <= '2026-12-11 00:00:00' AND (valid_to IS NULL OR valid_to > '2026-12-11 00:00:00') GROUP BY offering_id;
DELETE FROM cloud.voice_trunk_offering WHERE trunk_id = 5;

-- DID price lookups
SELECT 'fnn_expect_1' AS what, monthly_ex FROM cloud.voice_offering_did_price WHERE offering_id = @unl AND did_type = 'fnn';
SELECT 'mobile_expect_none' AS what, monthly_ex FROM cloud.voice_offering_did_price WHERE offering_id = @unl AND did_type = 'mobile';
