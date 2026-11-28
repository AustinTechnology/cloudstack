-- Licensed to the Apache Software Foundation (ASF) under one
-- or more contributor license agreements.  See the NOTICE file
-- distributed with this work for additional information
-- regarding copyright ownership.  The ASF licenses this file
-- to you under the Apache License, Version 2.0 (the
-- "License"); you may not use this file except in compliance
-- with the License.  You may obtain a copy of the License at
--
--   http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing,
-- software distributed under the License is distributed on an
-- "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
-- KIND, either express or implied.  See the License for the
-- specific language governing permissions and limitations
-- Smoke test of the tickets lane's SQL against MariaDB 10.11 (the build VM), with stand-in CloudStack tables for the columns the lane reads.
-- Run as root on a disposable server: it creates and drops a database called cloud.
-- Usage: sudo mariadb < sql_smoke_tickets.sql   (after applying halopsa-core.sql and halopsa-tickets.sql twice, see the README)
-- Every SELECT/INSERT/UPDATE/DELETE below is the statement text used in the Java code, with literals in place of the ? parameters.

-- stand-in CloudStack tables (only the columns the lane reads)
CREATE TABLE cloud.data_center (id bigint unsigned PRIMARY KEY, uuid varchar(40), name varchar(255));
CREATE TABLE cloud.host_pod_ref (id bigint unsigned PRIMARY KEY, uuid varchar(40));
CREATE TABLE cloud.cluster (id bigint unsigned PRIMARY KEY, uuid varchar(40));
CREATE TABLE cloud.domain (id bigint unsigned PRIMARY KEY, uuid varchar(40));
CREATE TABLE cloud.user (id bigint unsigned PRIMARY KEY, uuid varchar(40), email varchar(255));
CREATE TABLE cloud.host (id bigint unsigned PRIMARY KEY, uuid varchar(40), name varchar(255), status varchar(32), resource_state varchar(32), removed datetime);
CREATE TABLE cloud.vm_instance (id bigint unsigned PRIMARY KEY, uuid varchar(40), name varchar(255), instance_name varchar(255), domain_id bigint unsigned, account_id bigint unsigned, type varchar(32), state varchar(32), removed datetime);
CREATE TABLE cloud.alert (id bigint unsigned PRIMARY KEY, uuid varchar(40), type smallint, name varchar(255), subject varchar(999), content varchar(5000), created datetime, data_center_id bigint unsigned, pod_id bigint unsigned, cluster_id bigint unsigned, archived tinyint DEFAULT 0);
CREATE TABLE cloud.event (id bigint unsigned PRIMARY KEY, type varchar(50), state varchar(32), description varchar(1024), created datetime, level varchar(16), resource_id bigint, resource_type varchar(32), domain_id bigint, account_id bigint);
CREATE TABLE cloud.site_connection (id bigint unsigned PRIMARY KEY, uuid varchar(40), name varchar(512), domain_id bigint unsigned, removed datetime);
CREATE TABLE cloud.site_connection_maintenance (id bigint unsigned PRIMARY KEY, connection_id bigint unsigned, start_time datetime, end_time datetime, removed datetime);

INSERT INTO cloud.data_center VALUES (1, 'zone-1', 'Western Australia');
INSERT INTO cloud.host_pod_ref VALUES (1, 'pod-1');
INSERT INTO cloud.cluster VALUES (1, 'cluster-1');
INSERT INTO cloud.domain VALUES (5, 'dom-5');
INSERT INTO cloud.user VALUES (7, 'user-7', 'a@example.com');
INSERT INTO cloud.host VALUES (1, 'host-1', 'p1-hv01', 'Up', 'Enabled', NULL), (2, 'host-2', 'p1-hv02', 'Down', 'Maintenance', NULL);
INSERT INTO cloud.vm_instance VALUES (1, 'vm-1', 'VM1', 'i-5-1-VM', 5, 9, 'User', 'Running', NULL), (2, 'vm-2', 'VM2', 'i-5-2-VM', 5, 9, 'User', 'Stopped', NOW());
INSERT INTO cloud.alert VALUES (1, 'a1', 7, 'ALERT.COMPUTE.HOST', 'Host disconnected, name: p1-hv01', 'content', NOW(), 1, 1, 1, 0), (2, 'a2', 8, 'ALERT.USERVM', 'Unable to restart VM1', 'c', NOW(), 1, NULL, NULL, 0);
INSERT INTO cloud.event VALUES (1, 'BACKUP.CREATE', 'Completed', 'Backup failed', NOW(), 'ERROR', 1, 'VirtualMachine', 5, 9), (2, 'VM.START', 'Completed', 'ok', NOW(), 'INFO', 1, 'VirtualMachine', 5, 9);
INSERT INTO cloud.site_connection VALUES (1, 'sc-1', 'Site A - NBN', 5, NULL);
INSERT INTO cloud.site_connection_maintenance VALUES (1, 1, NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 1 HOUR, NULL);

-- RuleStore
INSERT INTO cloud.halo_alert_rule (uuid, name, priority_order, source, match_json, client_resolution, halo_ticket_type_id, halo_sla_id, halo_priority_id, halo_team, customer_visible, recovery_json, auto_resolve, resolve_status_id, correlate_window_s, reoccur_note_interval_s, enabled, note, created) VALUES ('r-1', 'host', 30, 'alert', '{}', 'internal', 27, 3, 2, NULL, 0, NULL, 1, 9, 86400, 3600, 1, 'n', NOW());
SELECT COUNT(*) AS n FROM cloud.halo_alert_rule;
SELECT * FROM cloud.halo_alert_rule WHERE removed IS NULL ORDER BY priority_order, id;
SELECT * FROM cloud.halo_alert_rule WHERE uuid = 'r-1' AND removed IS NULL;
UPDATE cloud.halo_alert_rule SET name = 'host2', priority_order = 31, source = 'alert', match_json = '{}', client_resolution = 'internal', halo_ticket_type_id = 27, halo_sla_id = 3, halo_priority_id = 2, halo_team = NULL, customer_visible = 0, recovery_json = NULL, auto_resolve = 1, resolve_status_id = 9, correlate_window_s = 86400, reoccur_note_interval_s = 3600, enabled = 1, note = 'n' WHERE id = 1;
UPDATE cloud.halo_alert_rule SET removed = NOW(), enabled = 0 WHERE id = 1;

-- LinkStoreJdbc
INSERT INTO cloud.halo_ticket_link (uuid, dedupe_key, halo_ticket_id, halo_client_id, rule_id, origin, resource_type, resource_uuid, customer_visible, summary, state, occurrence_count, first_seen, last_seen, last_note, resolved, create_attempts, created_by_user_id) VALUES ('l-1', 'cs:aaaaaaaa:p1-hv01', NULL, 12, 1, 'alert', 'Host', 'host-1', 0, 'sum', 'open', 1, NOW(), NOW(), NULL, NULL, 1, NULL);
SELECT * FROM cloud.halo_ticket_link WHERE dedupe_key = 'cs:aaaaaaaa:p1-hv01' AND state = 'open' ORDER BY id DESC LIMIT 1;
SELECT * FROM cloud.halo_ticket_link WHERE id = 1;
UPDATE cloud.halo_ticket_link SET halo_ticket_id = 9001, state = 'open', occurrence_count = 2, last_seen = NOW(), last_note = NOW(), resolved = NULL, create_attempts = 2, customer_visible = 0 WHERE id = 1;
SELECT * FROM cloud.halo_ticket_link WHERE state = 'open' ORDER BY id;
SELECT COUNT(*) AS n FROM cloud.halo_ticket_link WHERE halo_client_id = 12 AND origin IN ('alert','plugin') AND first_seen >= NOW() - INTERVAL 1 HOUR;
INSERT INTO cloud.halo_signal (source, source_id, name, subject, dedupe_key, rule_id, outcome, detail, created) VALUES ('alert', '1', 'ALERT.COMPUTE.HOST', 'subject', 'k', 1, 'ticketed', 'd', NOW());
INSERT INTO cloud.halo_signal (source, source_id, name, subject, dedupe_key, rule_id, outcome, detail, created) VALUES ('alert', '2', 'n', 's', 'k', NULL, 'suppressed_startup', NULL, NOW());

-- TicketMonitor
SELECT COUNT(*) AS n FROM cloud.halo_ticket_link WHERE state = 'open';
DELETE FROM cloud.halo_signal WHERE created < NOW() - INTERVAL 90 DAY;
SELECT * FROM cloud.halo_ticket_link WHERE state = 'open' AND halo_ticket_id IS NOT NULL ORDER BY last_polled IS NULL DESC, last_polled LIMIT 25;
UPDATE cloud.halo_ticket_link SET last_polled = NOW(), halo_status_id = 1, state = 'closed_in_halo', resolved = COALESCE(resolved, NOW()) WHERE id = 1;

-- AlertSource
SELECT COALESCE(MAX(id), 0) AS m FROM cloud.alert;
SELECT COALESCE(MAX(id), 0) AS m FROM cloud.alert WHERE created < NOW();
SELECT a.id, a.type, a.name, a.subject, a.content, a.created, dc.name AS zone_name, dc.uuid AS zone_uuid, p.uuid AS pod_uuid, c.uuid AS cluster_uuid FROM cloud.alert a LEFT JOIN cloud.data_center dc ON dc.id = a.data_center_id LEFT JOIN cloud.host_pod_ref p ON p.id = a.pod_id LEFT JOIN cloud.cluster c ON c.id = a.cluster_id WHERE a.id > 0 ORDER BY a.id LIMIT 500;
SELECT COALESCE(MAX(id), 0) AS m FROM cloud.event;
SELECT COALESCE(MAX(id), 0) AS m FROM cloud.event WHERE created < NOW();
SELECT e.id, e.type, e.level, e.description, e.created, e.resource_id, e.resource_type, e.domain_id, e.account_id FROM cloud.event e WHERE e.id > 0 AND e.level = 'ERROR' AND e.state = 'Completed' ORDER BY e.id LIMIT 500;
SELECT v.uuid, v.name, v.domain_id, v.account_id, d.uuid AS domain_uuid FROM cloud.vm_instance v JOIN cloud.domain d ON d.id = v.domain_id WHERE v.id = 1;

-- TargetsJdbc
SELECT v.uuid, v.name, v.domain_id, v.account_id, d.uuid AS domain_uuid FROM cloud.vm_instance v JOIN cloud.domain d ON d.id = v.domain_id WHERE (v.uuid = 'VM1' OR v.name = 'VM1' OR v.instance_name = 'VM1') AND v.type = 'User' ORDER BY v.removed IS NULL DESC LIMIT 1;
SELECT h.uuid, h.name FROM cloud.host h WHERE h.uuid = 'p1-hv01' OR h.name = 'p1-hv01' LIMIT 1;
SELECT c.uuid, c.name, c.domain_id, d.uuid AS domain_uuid FROM cloud.site_connection c LEFT JOIN cloud.domain d ON d.id = c.domain_id WHERE c.name = 'Site A - NBN' AND c.removed IS NULL LIMIT 1;

-- MaintenanceJdbc
INSERT INTO cloud.halo_maintenance_window (uuid, scope, scope_uuid, starts, ends, reason, created_by, created) VALUES ('w-1', 'host', 'host-1', NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 1 HOUR, 'r', 7, NOW());
INSERT INTO cloud.halo_maintenance_window (uuid, scope, scope_uuid, starts, ends, reason, created_by, created) VALUES ('w-2', 'global', NULL, NOW() + INTERVAL 1 DAY, NOW() + INTERVAL 2 DAY, 'r', 7, NOW());
SELECT COUNT(*) AS n FROM cloud.halo_maintenance_window WHERE removed IS NULL AND scope = 'global' AND starts <= NOW() AND ends > NOW();
SELECT COUNT(*) AS n FROM cloud.halo_maintenance_window WHERE removed IS NULL AND scope = 'host' AND scope_uuid = 'host-1' AND starts <= NOW() AND ends > NOW();
SELECT resource_state FROM cloud.host WHERE uuid = 'host-2';
SELECT COUNT(*) AS n FROM cloud.site_connection_maintenance sm JOIN cloud.site_connection c ON c.id = sm.connection_id WHERE c.uuid = 'sc-1' AND sm.removed IS NULL AND sm.start_time <= NOW() AND (sm.end_time IS NULL OR sm.end_time > NOW());

-- ProbeJdbc
SELECT status, resource_state FROM cloud.host WHERE uuid = 'host-1' AND removed IS NULL;
SELECT state FROM cloud.vm_instance WHERE uuid = 'vm-1';

-- HaloTicketManagerImpl
SELECT * FROM cloud.halo_alert_rule WHERE removed IS NULL AND uuid = 'r-1' ORDER BY priority_order, id;
SELECT * FROM cloud.halo_maintenance_window WHERE removed IS NULL ORDER BY starts DESC LIMIT 500;
SELECT COUNT(*) AS n FROM cloud.data_center WHERE uuid = 'zone-1';
SELECT COUNT(*) AS n FROM cloud.host_pod_ref WHERE uuid = 'pod-1';
SELECT COUNT(*) AS n FROM cloud.cluster WHERE uuid = 'cluster-1';
SELECT COUNT(*) AS n FROM cloud.host WHERE uuid = 'host-1';
SELECT COUNT(*) AS n FROM cloud.domain WHERE uuid = 'dom-5';
SELECT COUNT(*) AS n FROM cloud.vm_instance WHERE uuid = 'vm-1';
UPDATE cloud.halo_maintenance_window SET removed = NOW() WHERE uuid = 'w-1' AND removed IS NULL;
SELECT l.*, r.name AS rule_name FROM cloud.halo_ticket_link l LEFT JOIN cloud.halo_alert_rule r ON r.id = l.rule_id WHERE 1 = 1 AND l.state = 'open' AND l.halo_client_id = 12 AND l.resource_uuid = 'host-1' AND l.origin = 'alert' ORDER BY l.id DESC LIMIT 1000;
SELECT s.*, r.name AS rule_name FROM cloud.halo_signal s LEFT JOIN cloud.halo_alert_rule r ON r.id = s.rule_id WHERE 1 = 1 AND s.outcome = 'ticketed' AND s.dedupe_key = 'k' ORDER BY s.id DESC LIMIT 1000;

-- PortalService and HaloUserLinks
SELECT account_id, domain_id FROM cloud.vm_instance WHERE uuid = 'vm-1' AND removed IS NULL;
SELECT account_id FROM cloud.vm_instance WHERE uuid = 'vm-1' AND removed IS NULL;
SELECT created_by_user_id FROM cloud.halo_ticket_link WHERE id = 1;
SELECT * FROM cloud.halo_ticket_link WHERE halo_ticket_id = 9001 ORDER BY id DESC LIMIT 1;
SELECT * FROM cloud.halo_ticket_link WHERE halo_ticket_id IS NOT NULL AND halo_client_id IN (12,13) AND (customer_visible = 1 OR origin = 'portal') AND resource_uuid = 'vm-1' ORDER BY id DESC LIMIT 25;
SELECT * FROM cloud.halo_ticket_link WHERE halo_ticket_id IS NOT NULL ORDER BY id DESC LIMIT 25;
SELECT domain_id, account_id FROM cloud.vm_instance WHERE uuid = 'vm-1';
INSERT INTO cloud.halo_ticket_link (uuid, dedupe_key, halo_ticket_id, halo_client_id, origin, resource_type, resource_uuid, customer_visible, summary, state, occurrence_count, first_seen, last_seen, created_by_user_id) VALUES ('l-2', 'cs:portal:abc', 9002, 12, 'portal', 'VirtualMachine', 'vm-1', 1, 'sum', 'open', 1, NOW(), NOW(), 7);
SELECT email FROM cloud.user WHERE id = 7;
SELECT uuid, email FROM cloud.user WHERE id = 7;
INSERT INTO cloud.halo_user_link (cs_user_uuid, halo_client_id, halo_user_id, matched_by, refreshed) VALUES ('user-7', 12, 555, 'email', NOW()) ON DUPLICATE KEY UPDATE halo_user_id = VALUES(halo_user_id), refreshed = VALUES(refreshed);
INSERT INTO cloud.halo_user_link (cs_user_uuid, halo_client_id, halo_user_id, matched_by, refreshed) VALUES ('user-7', 12, NULL, 'email', NOW()) ON DUPLICATE KEY UPDATE halo_user_id = VALUES(halo_user_id), refreshed = VALUES(refreshed);
SELECT halo_user_id, refreshed FROM cloud.halo_user_link WHERE cs_user_uuid = 'user-7' AND halo_client_id = 12;

-- results that must hold
SELECT 'at most one open link per key is a service rule, not a constraint' AS note, COUNT(*) AS open_links FROM cloud.halo_ticket_link WHERE dedupe_key = 'cs:aaaaaaaa:p1-hv01' AND state = 'open';
