-- Numbers lane: a realistic volume for the EXPLAIN audit (an optimiser picks a full scan on a two-row table whatever the indexes say).
-- 2,000 trunks and Teams products, 20,000 numbers, 3,000 dialplans, 500 emergency locations, 500 call flows, 50,000 assignments, 5,000 offering rows.
USE cloud;
TRUNCATE `cloud`.`voice_trunk`; TRUNCATE `cloud`.`voice_did`; TRUNCATE `cloud`.`voice_did_trunk`; TRUNCATE `cloud`.`voice_dialplan`; TRUNCATE `cloud`.`voice_ipnd_location`; TRUNCATE `cloud`.`voice_callflow`; TRUNCATE `cloud`.`voice_assignment`;
TRUNCATE `cloud`.`voice_trunk_offering`; TRUNCATE `cloud`.`voice_offering`; TRUNCATE `cloud`.`voice_offering_domain`;
INSERT INTO cloud.voice_trunk (uuid, provider_id, type, carrier_id, sip_user, alias, state, created) SELECT CONCAT('t', seq), 1, 'sip', CONCAT('c', seq), CONCAT('7', seq), CONCAT('a', seq), 'Active', NOW() FROM seq_1_to_2000;
INSERT INTO cloud.voice_did (uuid, provider_id, number, range_size, is_range, kind, first_destination, created) SELECT CONCAT('d', seq), 1, CONCAT('6186', 100000 + seq), 1, 0, 'geographic', CONCAT('SIP/7', seq, '@sip.netsip.net.au'), NOW() FROM seq_1_to_20000;
INSERT INTO cloud.voice_did (uuid, provider_id, number, range_size, is_range, kind, created) SELECT CONCAT('g', seq), 1, CONCAT('6187', 10000 + seq, '#'), 10, 1, 'geographic', NOW() FROM seq_1_to_30;
INSERT INTO cloud.voice_did_trunk (did_id, trunk_id, valid_from) SELECT seq, 1 + (seq MOD 2000), '1970-01-01' FROM seq_1_to_20000;
INSERT INTO cloud.voice_dialplan (uuid, provider_id, carrier_id, name, created) SELECT CONCAT('p', seq), 1, CONCAT(seq), CONCAT('plan ', seq), NOW() FROM seq_1_to_3000;
INSERT INTO cloud.voice_ipnd_location (uuid, provider_id, carrier_id, name, created) SELECT CONCAT('l', seq), 1, CONCAT(seq), CONCAT('loc ', seq), NOW() FROM seq_1_to_500;
INSERT INTO cloud.voice_callflow (uuid, provider_id, carrier_id, name, created) SELECT CONCAT('f', seq), 1, CONCAT(seq), CONCAT('flow ', seq), NOW() FROM seq_1_to_500;
INSERT INTO cloud.voice_assignment (uuid, subject_type, provider_id, subject_key, shared, domain_id, valid_from, created) SELECT CONCAT('s', seq), 'did', NULL, CONCAT('6186', 100000 + seq), 0, 7 + (seq MOD 3), '2026-01-01', NOW() FROM seq_1_to_20000;
INSERT INTO cloud.voice_assignment (uuid, subject_type, provider_id, subject_key, shared, domain_id, valid_from, created) SELECT CONCAT('r', seq), 'trunk', NULL, CONCAT('7', seq), 0, 7 + (seq MOD 3), '2026-01-01', NOW() FROM seq_1_to_2000;
INSERT INTO cloud.voice_offering (uuid, name, trunk_type, state) SELECT CONCAT('o', seq), CONCAT('offer ', seq), 'sip', 'active' FROM seq_1_to_50;
INSERT INTO cloud.voice_trunk_offering (trunk_id, offering_id, valid_from) SELECT seq, 1 + (seq MOD 50), '2026-01-01' FROM seq_1_to_2000;
INSERT INTO cloud.voice_offering_domain (offering_id, domain_id) SELECT seq, 7 FROM seq_1_to_50;
ANALYZE TABLE cloud.voice_trunk, cloud.voice_did, cloud.voice_did_trunk, cloud.voice_dialplan, cloud.voice_ipnd_location, cloud.voice_callflow, cloud.voice_assignment, cloud.voice_trunk_offering, cloud.voice_offering, cloud.voice_offering_domain, cloud.domain;
