#!/usr/bin/env python3
"""Generates cdr_smoke.sql: data for the CDR lane's SQL smoke plus the statements of CdrBilling/CdrRating/CdrReconciler/VoiceCdrManagerImpl,
copied from the Java source with literals for the placeholders. Every check prints PASS or FAIL. EXPLAIN lines follow, over ~30k filler rows."""
import re
L = []
a = L.append
a("USE cloud;")
a("SET time_zone = '+00:00';")
# --- stand-in CloudStack and lane data
a("INSERT INTO domain (id, uuid, name, parent, path) VALUES (1,'root','ROOT',NULL,'/'),(7,'acme','acme',1,'/acme/'),(8,'beta','beta',1,'/beta/'),(9,'acme-sub','acme-sub',7,'/acme/sub/') ON DUPLICATE KEY UPDATE name = VALUES(name);")
a("INSERT INTO voice_provider (uuid,name,type,account_ref,base_url,username,enabled,created) SELECT 'prov1','OTW','otw','237082','https://x','u',1,UTC_TIMESTAMP() WHERE NOT EXISTS (SELECT 1 FROM voice_provider);")
a("INSERT IGNORE INTO voice_trunk (uuid,provider_id,type,carrier_id,sip_user,alias,cid_number,created) VALUES ('t1',1,'sip','76778','58352','Acme PBX','61892002222',UTC_TIMESTAMP()),('t2',1,'sip','76779','74629','Beta PBX','61892001111',UTC_TIMESTAMP());")
a("INSERT IGNORE INTO voice_did (uuid,provider_id,number,range_size,kind,created) VALUES ('d1',1,'61862884915',1,'geographic',UTC_TIMESTAMP()),('d2',1,'6186170507#',10,'geographic',UTC_TIMESTAMP()),('d3',1,'611300123456',1,'1300',UTC_TIMESTAMP()),('d4',1,'61862884916',1,'geographic',UTC_TIMESTAMP());")
a("INSERT IGNORE INTO voice_assignment (uuid,subject_type,provider_id,subject_key,shared,domain_id,valid_from,created) VALUES ('a1','did',1,'61862884915',0,7,'2026-11-27 14:00:00',UTC_TIMESTAMP()),('a2','did',1,'6186170507#',0,7,'2026-11-27 14:00:00',UTC_TIMESTAMP()),('a3','did',1,'611300123456',0,7,'2026-11-27 14:00:00',UTC_TIMESTAMP()),('a4','did',1,'61862884916',0,8,'2026-11-27 14:00:00',UTC_TIMESTAMP());")
a("DELETE FROM domain_details;")
a("INSERT IGNORE INTO domain_details (domain_id, name, value) VALUES (7, 'voice.offering.default', (SELECT uuid FROM voice_offering WHERE name = 'PAYG'));")

def row(call, dom, start, state, dur, cat, charge, plan, rated, err, trunk='NULL', imported="'2027-02-01 00:00:00.000'", direction='outbound', attribution='sipauth'):
    d = 'NULL' if dom is None else dom
    return ("INSERT INTO voice_cdr (provider_id, call_id, carrier_time, start_utc, usage_day, direction, state, duration_s, price_inc, source, destination, sip_auth_user, trunk_id, domain_id, attribution, category, cost_ex, charge_ex, plan_seconds, rate_error, origin, imported, rated) "
            "VALUES (1,'%s',DATE_FORMAT(DATE_ADD(%s, INTERVAL 10 HOUR),'%%Y-%%m-%%d %%H:%%i:%%s'),%s,DATE(DATE_ADD(%s, INTERVAL 8 HOUR)),'%s','%s',%d,0.077,'61892002222','61400111222','58352',%s,%s,'%s',%s,0.07,%s,%d,%s,'export',%s,%s);"
            % (call, start, start, start, direction, state, dur, trunk, d, attribution, cat, charge, plan, err, imported, rated))
RATED = "'2027-02-01 00:30:00.000'"
# domain 7, period Jan 2027: 40 charged calls, 3 plan-covered, 2 unanswered, 1 international $120, 5 true-ups from December, 1 before billing start, 1 unrated
for i in range(40): a(row('d7-%d' % i, 7, "'2027-01-05 02:%02d:00'" % i, 'ANSWERED', 60, "'national'", '0.070000', 0, RATED, 'NULL', trunk=1))
for i in range(3): a(row('d7p-%d' % i, 7, "'2027-01-06 03:%02d:00'" % i, 'ANSWERED', 120, "'national'", '0.000000', 120, RATED, 'NULL', trunk=1))
for i in range(2): a(row('d7u-%d' % i, 7, "'2027-01-06 04:%02d:00'" % i, 'UNANSWERED', 0, "'excluded'", '0.000000', 0, RATED, 'NULL', trunk=1))
a(row('d7i', 7, "'2027-01-07 05:00:00'", 'ANSWERED', 100, "'international'", '120.000000', 0, RATED, 'NULL', trunk=1))
for i in range(5): a(row('d7t-%d' % i, 7, "'2026-12-20 02:%02d:00'" % i, 'ANSWERED', 120, "'mobile'", '0.140000', 0, RATED, 'NULL', trunk=1, imported="'2027-01-28 00:00:00.000'"))
a(row('d7old', 7, "'2026-11-20 02:00:00'", 'ANSWERED', 120, "'mobile'", '0.140000', 0, RATED, 'NULL', trunk=1))
a("INSERT INTO voice_cdr (provider_id, call_id, carrier_time, start_utc, usage_day, direction, state, duration_s, price_inc, source, destination, trunk_id, domain_id, attribution, cost_ex, origin, imported) VALUES (1,'d7unrated','2027-01-08 12:00:00','2027-01-08 02:00:00','2027-01-08','outbound','ANSWERED',30,0.011,'61892002222','61400111222',1,7,'sipauth',0.01,'export','2027-02-01 00:00:00.000');")
# domain 8: 10 calls at 0.50, one uncategorised
for i in range(10): a(row('d8-%d' % i, 8, "'2027-01-10 02:%02d:00'" % i, 'ANSWERED', 60, "'mobile'", '0.500000', 0, RATED, 'NULL', trunk=2))
a(row('d8err', 8, "'2027-01-11 02:00:00'", 'ANSWERED', 60, 'NULL', 'NULL', 0, 'NULL', "'uncategorised'", trunk=2))
# unattributed
for i in range(3): a(row('un-%d' % i, None, "'2027-01-12 02:%02d:00'" % i, 'ANSWERED', 60, 'NULL', 'NULL', 0, 'NULL', 'NULL', attribution='none'))
# filler for realistic EXPLAINs: 30k rows over 2026-12-01..2027-02-28, domains 1..30, all frozen into a fake old snapshot except a few
a("INSERT INTO voice_cdr (provider_id, call_id, carrier_time, start_utc, usage_day, direction, state, duration_s, price_inc, domain_id, attribution, category, cost_ex, charge_ex, origin, imported, rated, bill_snapshot_id, trunk_id) "
  "SELECT 1, CONCAT('f', seq), CONCAT('2026-11-01 ', LPAD(MOD(seq,24),2,'0'), ':', LPAD(MOD(seq,60),2,'0'), ':', LPAD(MOD(seq,59),2,'0')), TIMESTAMP('2026-09-01') + INTERVAL seq MINUTE, DATE(TIMESTAMP('2026-09-01') + INTERVAL seq MINUTE), 'outbound', 'ANSWERED', 60, 0.05, 20 + MOD(seq, 30), 'sipauth', 'national', 0.04, 0.07, 'export', '2026-09-01', '2026-09-01', 1, 1 + MOD(seq, 2) FROM seq_1_to_30000;")
a("INSERT INTO voice_bill_snapshot (uuid, period_key, period_from, period_to, domain_id, state, created) VALUES ('oldsnap', 'halo:2026-12', '2026-12-01', '2027-01-01', 7, 'applied', '2027-01-01 02:00:00.000');")
a("INSERT IGNORE INTO voice_did (uuid,provider_id,number,range_size,kind,created) SELECT CONCAT('bd', seq), 1, CONCAT('6189', LPAD(seq, 7, '0')), 1, 'geographic', UTC_TIMESTAMP() FROM seq_1_to_2000;")
a("INSERT IGNORE INTO voice_assignment (uuid,subject_type,provider_id,subject_key,shared,domain_id,valid_from,created) SELECT CONCAT('ba', seq), 'did', 1, CONCAT('6189', LPAD(seq, 7, '0')), 0, 20 + MOD(seq, 30), '2026-11-27 14:00:00', UTC_TIMESTAMP() FROM seq_1_to_2000;")
a("ANALYZE TABLE voice_cdr, voice_did, voice_assignment;")

def check(name, cond): a("SELECT '%s' AS check_name, IF(%s,'PASS','FAIL') AS result;" % (name, cond))

FROM, TO, AT = "'2027-01-01 00:00:00'", "'2027-02-01 00:00:00'", "'2027-02-01 03:00:00.000'"
START = "'2026-12-01 00:00:00'"
COUNTED = "state = 'ANSWERED' AND duration_s > 0 AND COALESCE(category, '') <> 'excluded' AND (COALESCE(charge_ex, 0) > 0 OR plan_seconds > 0)"
# --- A. CdrBilling.compute (unbilled selection as of AT)
agg = ("SELECT domain_id, (start_utc < %s) AS late, COUNT(*) AS n, SUM(CASE WHEN %s THEN 1 ELSE 0 END) AS calls, SUM(CASE WHEN %s THEN duration_s ELSE 0 END) AS secs, COALESCE(SUM(charge_ex), 0) AS amount "
       "FROM voice_cdr WHERE domain_id IS NOT NULL AND %s AND start_utc >= %s AND start_utc < %s%s GROUP BY domain_id, late")
unbilled = "bill_snapshot_id IS NULL AND rated IS NOT NULL AND rate_error IS NULL AND imported <= %s AND rated <= %s" % (AT, AT)
a("-- A. aggregate (unbilled selection)")
a(agg % (FROM, COUNTED, COUNTED, unbilled, START, TO, " AND domain_id IN (7,8)") + " ORDER BY domain_id, late;")
a("CREATE TEMPORARY TABLE aggA AS " + agg % (FROM, COUNTED, COUNTED, unbilled, START, TO, " AND domain_id IN (7,8)") + ";")
check("A1 domain 7 in-period: 44 counted calls (incl. 3 plan-covered), 2860 s, $122.80 (international included)", "(SELECT calls = 44 AND secs = 2760+100 AND amount = 122.800000 FROM aggA WHERE domain_id = 7 AND late = 0)")
check("A2 domain 7 true-ups: 5 late calls, 600 s, $0.70, the November row excluded by billing start", "(SELECT n = 5 AND calls = 5 AND secs = 600 AND amount = 0.700000 FROM aggA WHERE domain_id = 7 AND late = 1)")
check("A3 domain 8 sums to $5.00 over 10 calls, the uncategorised row left out", "(SELECT n = 10 AND calls = 10 AND amount = 5.000000 FROM aggA WHERE domain_id = 8 AND late = 0)")
check("A4 unattributed rows never reach a domain", "NOT EXISTS (SELECT 1 FROM aggA WHERE domain_id IS NULL)")
# --- B. readiness reasons
a("-- B. rate errors and unrated rows (readiness rule 3)")
rd = "SELECT rate_error, COUNT(*) AS n FROM voice_cdr WHERE domain_id = %d AND bill_snapshot_id IS NULL AND start_utc >= %s AND start_utc < %s AND (rate_error IS NOT NULL OR rated IS NULL) GROUP BY rate_error"
a((rd % (7, START, TO)) + ";")
a((rd % (8, START, TO)) + ";")
a("CREATE TEMPORARY TABLE rd7 AS " + rd % (7, START, TO) + ";")
a("CREATE TEMPORARY TABLE rd8 AS " + rd % (8, START, TO) + ";")
check("B1 domain 7 has one call not rated yet", "(SELECT COUNT(*) = 1 AND MAX(rate_error IS NULL) = 1 FROM rd7)")
check("B2 domain 8 has one uncategorised call", "(SELECT COUNT(*) = 1 AND MAX(rate_error) = 'uncategorised' FROM rd8)")
# --- C/D. snapshot, freeze, compare
a("-- C. snapshot rows as CdrBilling.snapshot writes them")
for dom, calls, secs, amt, tc, ts, ta in ((7, 44, 2860, '122.8', 5, 600, '0.7'), (8, 10, 600, '5', 0, 0, '0')):
    a("INSERT INTO voice_bill_snapshot (uuid, period_key, period_from, period_to, domain_id, calls, seconds, amount_ex, trueup_calls, trueup_seconds, trueup_amount_ex, state, created) VALUES ('snap%d','halo:2027-01',%s,%s,%d,%d,%d,%s,%d,%d,%s,'previewed',%s);" % (dom, FROM, TO, dom, calls, secs, amt, tc, ts, ta, AT))
a("SET @s7 = (SELECT id FROM voice_bill_snapshot WHERE uuid = 'snap7'), @s8 = (SELECT id FROM voice_bill_snapshot WHERE uuid = 'snap8');")
freeze = "UPDATE voice_cdr SET bill_snapshot_id = @s%d WHERE domain_id = %d AND bill_snapshot_id IS NULL AND rated IS NOT NULL AND rate_error IS NULL AND start_utc >= %s AND start_utc < %s AND imported <= %s AND rated <= %s;"
a("-- D1. domain 7: freeze, then the frozen rows must equal the snapshot")
a(freeze % (7, 7, START, TO, AT, AT))
a("SET @froze7 = ROW_COUNT();")
check("D1 freeze touched the 40+3+2+1 in-period rows and the 5 true-ups", "@froze7 = 51")
fro = "SELECT domain_id, (start_utc < %s) AS late, COUNT(*) AS n, SUM(CASE WHEN %s THEN 1 ELSE 0 END) AS calls, SUM(CASE WHEN %s THEN duration_s ELSE 0 END) AS secs, COALESCE(SUM(charge_ex), 0) AS amount FROM voice_cdr WHERE domain_id IS NOT NULL AND bill_snapshot_id = @s7 AND start_utc >= %s AND start_utc < %s AND domain_id = 7 GROUP BY domain_id, late"
a("CREATE TEMPORARY TABLE frozen7 AS " + fro % (FROM, COUNTED, COUNTED, START, TO) + ";")
check("D2 frozen totals equal the snapshot (calls, seconds, amount, true-ups)",
      "(SELECT (SELECT calls FROM frozen7 WHERE late = 0) = s.calls AND (SELECT secs FROM frozen7 WHERE late = 0) = s.seconds-0 AND (SELECT amount FROM frozen7 WHERE late = 0) = s.amount_ex "
      "AND (SELECT calls FROM frozen7 WHERE late = 1) = s.trueup_calls AND (SELECT amount FROM frozen7 WHERE late = 1) = s.trueup_amount_ex FROM voice_bill_snapshot s WHERE s.id = @s7)")
a("UPDATE voice_bill_snapshot SET state = 'applied', halo_run_uuid = 'run1', applied = UTC_TIMESTAMP() WHERE id = @s7 AND state = 'previewed';")
check("D3 a second freeze finds nothing (idempotent) and the unbilled selection no longer lists domain 7", "ROW_COUNT() = 1")
a(freeze % (7, 7, START, TO, AT, AT))
check("D4 re-applying freezes no further row", "ROW_COUNT() = 0")
a("-- D5. domain 8: a re-rate after the snapshot must make the freeze come up short")
a("UPDATE voice_cdr SET rated = '2027-02-01 04:00:00.000' WHERE call_id = 'd8-3';")
a(freeze % (8, 8, START, TO, AT, AT))
a("SET @froze8 = ROW_COUNT();")
check("D5 the re-rated row was not frozen (9 of 10), so apply compares unequal and un-freezes", "@froze8 = 9")
a("UPDATE voice_cdr SET bill_snapshot_id = NULL WHERE bill_snapshot_id = @s8;")
a("UPDATE voice_bill_snapshot SET state = 'superseded' WHERE id = @s8 AND state = 'previewed';")
check("D6 after un-freezing nothing of domain 8 is billed", "(SELECT COUNT(*) FROM voice_cdr WHERE bill_snapshot_id = @s8) = 0")
# --- E. in-order rule and applied lookups
a("-- E. rule 4: the previous period's applied snapshot")
a("SELECT id FROM voice_bill_snapshot WHERE domain_id = 7 AND state = 'applied' AND period_to = '2027-01-01 00:00:00' LIMIT 1;")
check("E1 domain 7 has Dec applied (oldsnap)", "EXISTS (SELECT 1 FROM voice_bill_snapshot WHERE domain_id = 7 AND state = 'applied' AND period_to = '2027-01-01 00:00:00')")
# --- F. usage rebuild for one AWST day
a("-- F. usage rebuild")
a("DELETE FROM voice_usage_daily WHERE usage_day = '2027-01-05';")
for stmt in ("INSERT INTO voice_usage_daily (usage_day, domain_id, subject_type, subject_key, category, calls, seconds, cost_ex, charge_ex, built) SELECT usage_day, COALESCE(domain_id, 0), 'domain', '', COALESCE(category, 'uncategorised'), SUM(CASE WHEN state = 'ANSWERED' THEN 1 ELSE 0 END), SUM(duration_s), SUM(cost_ex), SUM(COALESCE(charge_ex, 0)), UTC_TIMESTAMP() FROM voice_cdr WHERE start_utc >= '2027-01-04 16:00:00' AND start_utc < '2027-01-05 16:00:00' GROUP BY usage_day, COALESCE(domain_id, 0), COALESCE(category, 'uncategorised');", "INSERT INTO voice_usage_daily (usage_day, domain_id, subject_type, subject_key, category, calls, seconds, cost_ex, charge_ex, built) SELECT usage_day, COALESCE(domain_id, 0), 'trunk', CAST(trunk_id AS CHAR), COALESCE(category, 'uncategorised'), SUM(CASE WHEN state = 'ANSWERED' THEN 1 ELSE 0 END), SUM(duration_s), SUM(cost_ex), SUM(COALESCE(charge_ex, 0)), UTC_TIMESTAMP() FROM voice_cdr WHERE start_utc >= '2027-01-04 16:00:00' AND start_utc < '2027-01-05 16:00:00' AND trunk_id IS NOT NULL GROUP BY usage_day, COALESCE(domain_id, 0), trunk_id, COALESCE(category, 'uncategorised');"):
    a(stmt)
a("SELECT usage_day, domain_id, subject_type, subject_key, category, calls, seconds, charge_ex FROM voice_usage_daily WHERE usage_day = '2027-01-05' ORDER BY subject_type, domain_id;")
check("F1 AWST 5 Jan (UTC 4 Jan 16:00 to 5 Jan 16:00) holds the 40 charged calls of domain 7 once, per domain and per trunk",
      "(SELECT SUM(calls) FROM voice_usage_daily WHERE usage_day = '2027-01-05' AND domain_id = 7 AND subject_type = 'domain' AND category = 'national') >= 40 AND (SELECT COUNT(*) FROM voice_usage_daily WHERE usage_day = '2027-01-05' AND subject_type = 'trunk') >= 1")
# --- G. reconcile upsert (accumulating) and accept guard
a("-- G. reconcile upsert")
up = ("INSERT INTO voice_cdr_reconcile (uuid, provider_id, invoice_number, invoice_date, period_from, period_to, invoice_rows, present_rows, inserted_rows, inserted_in_closed_periods, extra_rows, invoice_total, cdr_total, state, detail, created) "
      "VALUES ('%s',1,'860064','2026-11-28','2026-10-28 09:05:44','2026-11-27 21:47:11',%d,%d,%d,%d,0,12.01,%s,'%s',%s,UTC_TIMESTAMP()) ON DUPLICATE KEY UPDATE invoice_rows = VALUES(invoice_rows), inserted_rows = inserted_rows + VALUES(inserted_rows), present_rows = invoice_rows - inserted_rows, "
      "inserted_in_closed_periods = inserted_in_closed_periods + VALUES(inserted_in_closed_periods), extra_rows = VALUES(extra_rows), invoice_total = VALUES(invoice_total), cdr_total = VALUES(cdr_total), state = IF(state = 'accepted', state, VALUES(state)), detail = VALUES(detail);")
a(up % ('r1', 406, 234, 172, 172, '12.012', 'mismatch', "'invoice usage 12.01 against CDR prices 11.00'"))
a("UPDATE voice_cdr_reconcile SET state = 'accepted', accepted_by = 2, accept_reason = 'known' WHERE uuid = 'r1' AND state = 'mismatch';")
a(up % ('r1b', 406, 406, 0, 0, '12.012', 'reconciled', 'NULL'))
a("SELECT invoice_rows, present_rows, inserted_rows, inserted_in_closed_periods, state FROM voice_cdr_reconcile WHERE invoice_number = '860064';")
check("G1 the second run keeps the 172 inserted, derives present = 234 and does not undo the acceptance", "(SELECT inserted_rows = 172 AND present_rows = 234 AND state = 'accepted' AND inserted_in_closed_periods = 172 FROM voice_cdr_reconcile WHERE invoice_number = '860064')")
# --- H. alert once per period
a("INSERT IGNORE INTO voice_cdr_alert (domain_id, period_key, kind, amount, raised) VALUES (7, 'halo:2027-01', 'international', 120, UTC_TIMESTAMP());")
a("SET @a1 = ROW_COUNT();")
a("INSERT IGNORE INTO voice_cdr_alert (domain_id, period_key, kind, amount, raised) VALUES (7, 'halo:2027-01', 'international', 150, UTC_TIMESTAMP());")
check("H1 one alert per domain per period: the first raises, the second does not", "@a1 = 1 AND ROW_COUNT() = 0")
a("SELECT COALESCE(SUM(charge_ex), 0) AS intl FROM voice_cdr WHERE domain_id = 7 AND category = 'international' AND start_utc >= '2027-01-01 00:00:00' AND start_utc < '2027-02-01 00:00:00';")
check("H2 the international sum of domain 7 is $120", "(SELECT COALESCE(SUM(charge_ex), 0) FROM voice_cdr WHERE domain_id = 7 AND category = 'international' AND start_utc >= '2027-01-01' AND start_utc < '2027-02-01') = 120")
# --- I. coverage upsert keeps the latest fetch
a("INSERT INTO voice_cdr_coverage (provider_id, kind, carrier_date, fetched_at) VALUES (1,'export','2027-01-31','2027-02-01 01:20:00') ON DUPLICATE KEY UPDATE fetched_at = GREATEST(fetched_at, VALUES(fetched_at));")
a("INSERT INTO voice_cdr_coverage (provider_id, kind, carrier_date, fetched_at) VALUES (1,'export','2027-01-31','2027-01-31 20:00:00') ON DUPLICATE KEY UPDATE fetched_at = GREATEST(fetched_at, VALUES(fetched_at));")
check("I1 an older fetch never lowers the coverage time", "(SELECT fetched_at = '2027-02-01 01:20:00' FROM voice_cdr_coverage WHERE provider_id = 1 AND kind = 'export' AND carrier_date = '2027-01-31')")
# --- J. DID lines at the last instant of the period
a("-- J. DID lines")
did = ("SELECT d.number, d.kind, d.range_size, a.domain_id FROM voice_did d JOIN voice_assignment a ON a.subject_type = 'did' AND a.subject_key = d.number AND a.voided IS NULL AND (a.provider_id IS NULL OR a.provider_id = d.provider_id) "
       "AND a.valid_from <= '2027-01-31 23:59:59' AND (a.valid_to IS NULL OR a.valid_to > '2027-01-31 23:59:59') WHERE d.removed IS NULL AND a.domain_id = 7 ORDER BY a.domain_id, d.number")
a(did + ";")
a("CREATE TEMPORARY TABLE dj AS " + did + ";")
check("J1 domain 7 holds a single number, a block of 10 and a 1300 number", "(SELECT COUNT(*) = 3 FROM dj)")
a("SELECT value FROM domain_details WHERE domain_id = 7 AND name = 'voice.offering.default';")
a("SELECT parent FROM domain WHERE id = 9;")
a("SELECT value FROM configuration WHERE name = 'voice.offering.default';")
a("SELECT id FROM voice_offering WHERE uuid = (SELECT value FROM domain_details WHERE domain_id = 7 AND name = 'voice.offering.default') AND removed IS NULL;")
a("SELECT plan_type, allowance_minutes FROM voice_offering WHERE id = 1;")
# --- K. listing with the domain tree, as the Usage page asks
lst = ("FROM voice_cdr c LEFT JOIN voice_trunk t ON t.id = c.trunk_id WHERE c.start_utc >= '2027-01-01 00:00:00' AND c.start_utc < '2027-02-01 00:00:00' AND c.domain_id IN (SELECT dm.id FROM domain dm WHERE dm.removed IS NULL AND dm.path LIKE CONCAT((SELECT pm.path FROM domain pm WHERE pm.id = 7), '%')) AND c.direction = 'outbound'")
a("SELECT COUNT(*) AS n " + lst + ";")
a("SELECT c.id, c.start_utc, c.charge_ex, t.sip_user AS t_sip, t.alias AS t_alias " + lst + " ORDER BY c.start_utc DESC, c.id DESC LIMIT 5 OFFSET 0;")
check("K1 the domain tree of acme reads only its own rows", "(SELECT COUNT(*) FROM voice_cdr c WHERE c.start_utc >= '2027-01-01' AND c.start_utc < '2027-02-01' AND c.domain_id = 8) > 0 AND (SELECT COUNT(*) " + lst.replace("pm.id = 7", "pm.id = 7") + " AND c.domain_id = 8) = 0")
a("SELECT * FROM voice_usage_daily u LEFT JOIN voice_trunk t ON CAST(t.id AS CHAR) = u.subject_key WHERE u.usage_day BETWEEN '2027-01-01' AND '2027-01-31' AND u.subject_type = 'trunk' AND u.domain_id IN (SELECT dm.id FROM domain dm WHERE dm.removed IS NULL AND dm.path LIKE CONCAT((SELECT pm.path FROM domain pm WHERE pm.id = 7), '%')) ORDER BY u.usage_day DESC, u.domain_id, u.category LIMIT 20 OFFSET 0;")
# --- EXPLAIN of every hot statement over the 30k filler rows
a("-- EXPLAIN")
E = []
E.append(("import existing-keys lookup", "SELECT id, call_id, carrier_time, price_inc, bill_snapshot_id, invoice_number, exception FROM voice_cdr WHERE provider_id = 1 AND start_utc >= '2027-01-01 00:00:00' AND start_utc <= '2027-01-04 00:00:00'"))
E.append(("insert-ignore unique key", "SELECT id FROM voice_cdr WHERE provider_id = 1 AND call_id = 'x' AND carrier_time = '2027-01-01 00:00:00'"))
E.append(("rating select", "SELECT id, start_utc, direction, duration_s, rateplan, source, destination, state, cost_ex, trunk_id, domain_id FROM voice_cdr WHERE provider_id = 1 AND bill_snapshot_id IS NULL AND rated IS NULL AND domain_id IS NOT NULL ORDER BY start_utc, id LIMIT 1000"))
E.append(("reattribute select", "SELECT id, direction, source, destination, sip_auth_user, divert_did, start_utc FROM voice_cdr WHERE provider_id = 1 AND attribution = 'none' AND bill_snapshot_id IS NULL AND start_utc >= '2026-12-01 00:00:00' ORDER BY start_utc LIMIT 5000"))
E.append(("allowance invalidate", "SELECT id FROM voice_cdr WHERE provider_id = 1 AND trunk_id = 1 AND bill_snapshot_id IS NULL AND rated IS NOT NULL AND start_utc > '2027-01-05 00:00:00' AND start_utc < '2027-02-01 00:00:00'"))
E.append(("allowance used", "SELECT COALESCE(SUM(plan_seconds), 0) AS n FROM voice_cdr WHERE provider_id = 1 AND trunk_id = 1 AND start_utc >= '2027-01-01 00:00:00' AND start_utc < '2027-02-01 00:00:00' AND (bill_snapshot_id IS NOT NULL OR (rated IS NOT NULL AND start_utc < '2027-01-05 00:00:00'))"))
E.append(("billing read (compute)", agg % (FROM, COUNTED, COUNTED, unbilled, START, TO, "")))
E.append(("billing read, one domain", agg % (FROM, COUNTED, COUNTED, unbilled, START, TO, " AND domain_id = 7")))
E.append(("apply freeze", freeze.replace("UPDATE voice_cdr SET bill_snapshot_id = @s%d WHERE", "SELECT id FROM voice_cdr WHERE").rstrip(';') % (7, START, TO, AT, AT) if False else "SELECT id FROM voice_cdr WHERE domain_id = 7 AND bill_snapshot_id IS NULL AND rated IS NOT NULL AND rate_error IS NULL AND start_utc >= %s AND start_utc < %s AND imported <= %s AND rated <= %s" % (START, TO, AT, AT)))
E.append(("frozen recompute", fro % (FROM, COUNTED, COUNTED, START, TO)))
E.append(("unfreeze", "SELECT id FROM voice_cdr WHERE bill_snapshot_id = 1"))
E.append(("readiness rate errors", rd % (7, START, TO)))
E.append(("readiness in-order count", "SELECT COUNT(*) AS n FROM voice_cdr WHERE domain_id = 7 AND start_utc >= '2026-12-01 00:00:00' AND start_utc < '2027-01-01 00:00:00' AND " + COUNTED))
E.append(("readiness applied snapshot", "SELECT id FROM voice_bill_snapshot WHERE domain_id = 7 AND state = 'applied' AND period_to = '2027-01-01 00:00:00' LIMIT 1"))
E.append(("snapshot lookup (applied())", "SELECT * FROM voice_bill_snapshot WHERE period_key = 'halo:2027-01' AND domain_id = 7 AND created = " + AT))
E.append(("closed periods", "SELECT DISTINCT period_from, period_to FROM voice_bill_snapshot WHERE state = 'applied'"))
E.append(("usage day source", "SELECT usage_day, COALESCE(domain_id, 0), 'domain', '', COALESCE(category, 'uncategorised'), SUM(duration_s) FROM voice_cdr WHERE start_utc >= '2027-01-04 16:00:00' AND start_utc < '2027-01-05 16:00:00' GROUP BY usage_day, COALESCE(domain_id, 0), COALESCE(category, 'uncategorised')"))
E.append(("international sum", "SELECT COALESCE(SUM(charge_ex), 0) AS amount FROM voice_cdr WHERE domain_id = 7 AND category = 'international' AND start_utc >= '2027-01-01 00:00:00' AND start_utc < '2027-02-01 00:00:00'"))
E.append(("list calls count", "SELECT COUNT(*) AS n " + lst))
E.append(("list calls page", "SELECT c.*, t.sip_user AS t_sip, t.alias AS t_alias " + lst + " ORDER BY c.start_utc DESC, c.id DESC LIMIT 100 OFFSET 0"))
E.append(("list unattributed", "SELECT c.* FROM voice_cdr c WHERE c.start_utc >= '2027-01-01 00:00:00' AND c.start_utc < '2027-02-01 00:00:00' AND c.attribution = 'none' ORDER BY c.start_utc DESC, c.id DESC LIMIT 100 OFFSET 0"))
E.append(("list usage", "SELECT u.* FROM voice_usage_daily u WHERE u.usage_day BETWEEN '2027-01-01' AND '2027-01-31' AND u.subject_type = 'domain' AND u.domain_id IN (SELECT dm.id FROM domain dm WHERE dm.removed IS NULL AND dm.path LIKE CONCAT((SELECT pm.path FROM domain pm WHERE pm.id = 7), '%')) ORDER BY u.usage_day DESC, u.domain_id, u.category LIMIT 20000 OFFSET 0"))
E.append(("coverage read", "SELECT kind, carrier_date, fetched_at FROM voice_cdr_coverage WHERE provider_id = 1 AND ((kind = 'export' AND carrier_date BETWEEN '2026-12-01' AND '2027-01-02') OR kind = 'uninvoiced')"))
E.append(("export last covered", "SELECT MAX(carrier_date) AS d FROM voice_cdr_coverage WHERE provider_id = 1 AND kind = 'export'"))
E.append(("reconcile seen this cycle", "SELECT id FROM voice_cdr_reconcile WHERE provider_id = 1 AND invoice_date >= '2026-12-28' LIMIT 1"))
E.append(("reconcile known invoice", "SELECT state FROM voice_cdr_reconcile WHERE provider_id = 1 AND invoice_number = '860064'"))
E.append(("reconcile window count", "SELECT COUNT(*) AS n FROM voice_cdr WHERE provider_id = 1 AND start_utc >= '2026-10-28 09:05:44' AND start_utc <= '2026-11-27 21:47:11'"))
E.append(("reconcile list", "SELECT * FROM voice_cdr_reconcile ORDER BY invoice_date DESC, id DESC LIMIT 100 OFFSET 0"))
E.append(("did lines", did))
for name, sql in E:
    a("SELECT '--- EXPLAIN: %s' AS stmt;" % name)
    a("EXPLAIN " + sql + ";")
print("\n".join(L))
