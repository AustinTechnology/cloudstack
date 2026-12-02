#!/usr/bin/env python3
"""Directory lane smoke: runs the lane's own SQL constants (read from DirectoryStore.java, so the text under test is the text that ships) on a real MariaDB.

    python3 directory_smoke.py <java-source-root> > smoke.sql

Every check prints PASS or FAIL. Scenario (DESIGN 3.2 user_count, 6.2, 6.4), on a fresh database where the two sources get ids 1 and 2:
  1. a good read is current on its day and carried forward after it; before the first read there is no row (never zero);
  2. a failed read never replaces a good read of the same day, a good read replaces a failed one;
  3. FIND_IN_SET matches whole product keys only (rds does not match rds.sal), and a second product on the same group is found;
  4. an ended source still answers the days before its end, not the end day or later;
  5. domainsWithSource lists active sources only; RECENT returns the newest first.
"""
import sys

sys.path.insert(0, __file__.rsplit("/", 1)[0])
import sql_audit  # noqa: E402
from db_smoke import bind  # noqa: E402


def main():
    root = sys.argv[1]
    c = sql_audit.constants(open(root + "/org/apache/cloudstack/licensing/directory/DirectoryStore.java").read())
    out = ["SET sql_mode = '';", "USE cloud;", "DELETE FROM spla_user_count;", "DELETE FROM spla_directory_source;"]

    def run(sql, *values):
        out.append(bind(sql, list(values)) + ";")

    def check(label, sql, values, columns, expected):
        """The first row of the statement, columns joined by comma ('none' when no row), must equal expected."""
        q = bind(sql, list(values))
        cols = ", ".join("q.`%s`" % x for x in columns)
        out.append("SELECT '%s' AS test, IF(COALESCE((SELECT CONCAT_WS(',', %s) FROM (%s) q LIMIT 1), 'none') = '%s', 'PASS', 'FAIL') AS result;" % (label, cols, q, expected))

    run(c["INSERT_SOURCE"], "s1", 7, "entra", "t", "g", "Group", "rds.sal,office.std.sal", 1, "2027-01-01 00:00:00", 1)
    run(c["INSERT_SOURCE"], "s2", 8, "entra", "t", "g", None, "rds.sal", 1, "2027-01-01 00:00:00", 1)
    out.append("SELECT 'source ids are 1 and 2' AS test, IF((SELECT GROUP_CONCAT(id ORDER BY id) FROM spla_directory_source) = '1,2', 'PASS', 'FAIL') AS result;")

    run(c["UPSERT_OK"], 1, "2027-01-10", "2027-01-10 18:05:00", 12)
    run(c["UPSERT_FAILED"], 1, "2027-01-11", "2027-01-11 18:05:00", "HTTP 403/Authorization_RequestDenied")
    for_day = c["SELECT_FOR_DAY"]
    cols = ["source_id", "day", "count"]
    check("1a read on the day is current", for_day, [7, "rds.sal", "2027-01-10", "2027-01-10"], cols, "1,2027-01-10,12")
    check("1b failed day carries the last good count", for_day, [7, "rds.sal", "2027-01-11", "2027-01-11"], cols, "1,2027-01-10,12")
    check("1c a later day still carries it", for_day, [7, "rds.sal", "2027-01-20", "2027-01-20"], cols, "1,2027-01-10,12")
    check("1d before the first read there is no count", for_day, [7, "rds.sal", "2027-01-09", "2027-01-09"], cols, "none")
    check("1e another domain has no count", for_day, [8, "rds.sal", "2027-01-10", "2027-01-10"], cols, "none")

    run(c["UPSERT_FAILED"], 1, "2027-01-10", "2027-01-10 19:00:00", "HTTP 500")
    check("2a a failed read does not replace a good one", c["SELECT_DAY"], [1, "2027-01-10"], ["status", "count", "error_class"], "ok,12")
    run(c["UPSERT_OK"], 1, "2027-01-11", "2027-01-11 20:00:00", 15)
    check("2b a good read replaces a failed one", c["SELECT_DAY"], [1, "2027-01-11"], ["status", "count"], "ok,15")
    run(c["UPSERT_OK"], 1, "2027-01-11", "2027-01-11 21:00:00", 16)
    out.append("SELECT '2c one row per source and day' AS test, IF((SELECT COUNT(*) FROM spla_user_count WHERE source_id = 1 AND day = '2027-01-11') = 1, 'PASS', 'FAIL') AS result;")
    check("2d the latest good read of the day wins", c["SELECT_DAY"], [1, "2027-01-11"], ["count"], "16")

    check("3a rds does not match rds.sal", for_day, [7, "rds", "2027-01-20", "2027-01-20"], cols, "none")
    check("3b the second product of the group is found", for_day, [7, "office.std.sal", "2027-01-20", "2027-01-20"], cols, "1,2027-01-11,16")

    run(c["UPSERT_OK"], 2, "2027-01-10", "2027-01-10 18:05:00", 5)
    run(c["REMOVE_SOURCE"], "2027-01-12 10:00:00", 2)
    check("4a an ended source answers the days before its end", for_day, [8, "rds.sal", "2027-01-11", "2027-01-11"], cols, "2,2027-01-10,5")
    check("4b not the end day", for_day, [8, "rds.sal", "2027-01-12", "2027-01-12"], cols, "none")
    check("4c not later", for_day, [8, "rds.sal", "2027-01-20", "2027-01-20"], cols, "none")

    check("5a only active sources have domains", c["SELECT_DOMAINS"], ["rds.sal"], ["domain_id"], "7")
    check("5b latest reading is the newest day", c["SELECT_LATEST"], [1], ["day", "status"], "2027-01-11,ok")
    check("5c recent returns the newest first", c["SELECT_RECENT"], [1, 5], ["day"], "2027-01-11")
    check("5d latest good", c["SELECT_LATEST_OK"], [1], ["day", "count"], "2027-01-11,16")
    check("5e range", c["SELECT_RANGE"], [1, "2027-01-01", "2027-01-31"], ["day"], "2027-01-11")
    check("5f by domain", c["SELECT_BY_DOMAIN"], [8], ["id"], "none")
    check("5g by uuid keeps an ended source", c["SELECT_BY_UUID"], ["s2"], ["id", "enabled"], "2,0")
    print("\n".join(out))


if __name__ == "__main__":
    main()
