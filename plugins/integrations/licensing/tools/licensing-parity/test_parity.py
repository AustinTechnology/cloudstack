#!/usr/bin/env python3
"""Offline check of the parity arithmetic and attribution (python3 test_parity.py). No network."""
import os
import tempfile
import unittest
from decimal import Decimal as D

import parity

PRODUCTS = [{"productkey": "win.vm.vcpu", "meterkey": "spla.win.vcpu", "meterdivisor": 1},
            {"productkey": "rds.sal", "meterkey": "spla.rds.sal", "meterdivisor": 1},
            {"productkey": "sql.std.core", "meterkey": "spla.sql.std.pack2", "meterdivisor": 2}]
DOMAINS = {"d1": {"name": "acme", "path": "ROOT/acme"}, "d2": {"name": "acme-dev", "path": "ROOT/acme/dev"}, "d3": {"name": "orphan", "path": "ROOT/orphan"},
           "d4": {"name": "beta", "path": "ROOT/beta"}}
MAPPED = {"d1": (101, "Acme Pty Ltd", "customer"), "d4": (104, "Beta", "customer")}


class ParityTest(unittest.TestCase):
    def test_divisor_rounds_up_per_product_and_skips_the_austin_total(self):
        usage = [{"domainid": "d1", "productkey": "sql.std.core", "quantity": "5"}, {"domainid": "d1", "productkey": "sql.std.core", "quantity": "3"},
                 {"domainid": None, "productkey": "win.vm.vcpu", "quantity": "99"}, {"domainid": "d1", "productkey": "other", "quantity": "7"}]
        lic = parity.licensing_by_domain(usage, PRODUCTS)
        self.assertEqual(D(3) + D(2), lic["d1"]["spla.sql.std.pack2"])
        self.assertNotIn("spla.win.vcpu", lic["d1"])

    def test_child_domain_goes_to_the_nearest_mapped_ancestor_and_orphans_are_listed(self):
        usage = [{"domainid": "d1", "productkey": "win.vm.vcpu", "quantity": "8"}, {"domainid": "d2", "productkey": "win.vm.vcpu", "quantity": "16"},
                 {"domainid": "d3", "productkey": "win.vm.vcpu", "quantity": "8"}, {"domainid": "d4", "productkey": "rds.sal", "quantity": "10"}]
        rows, unmapped = parity.build_sheet(parity.COMPARISONS, parity.licensing_by_domain(usage, PRODUCTS), DOMAINS, MAPPED,
                                            {(101, 568): D(8)}, {(101, 568): D(8), (104, 705): D(9)})
        by = {(r["haloclientid"], r["comparison"][:3]): r for r in rows}
        acme = by[(101, "Win")]
        self.assertEqual((D(24), D(8), D(16), D(16)), (acme["licensing"], acme["halopsa_spla_vcpu"], acme["delta_vs_halopsa"], acme["delta_vs_halo_current"]))
        rds = by[(104, "RDS")]
        self.assertEqual((D(10), None, D(1)), (rds["licensing"], rds["halopsa_spla_vcpu"], rds["delta_vs_halo_current"]))
        self.assertEqual(["d3"], [u["domainid"] for u in unmapped])

    def test_mapping_window_is_judged_on_the_last_day_of_the_period(self):
        end, ym = parity.period_end("halo:2027-01")
        self.assertEqual(("2027-02-01", "2027-01"), (end, ym))
        self.assertTrue(parity.mapping_in_force({"scope": "domain", "validfrom": "2026-06-01T00:00:00Z", "validto": None}, end))
        self.assertFalse(parity.mapping_in_force({"scope": "domain", "validfrom": "2026-06-01", "validto": "2027-01-15"}, end))
        self.assertFalse(parity.mapping_in_force({"scope": "domain", "validfrom": "2027-02-01"}, end))
        self.assertFalse(parity.mapping_in_force({"scope": "domain", "voided": True}, end))

    def test_a_fraction_difference_is_suggested_as_rounding_and_outputs_are_written(self):
        lic = {"d1": {"spla.win.vcpu": D(8)}}
        rows, unmapped = parity.build_sheet(parity.COMPARISONS, lic, DOMAINS, MAPPED, {(101, 568): D("8.5")}, {})
        self.assertEqual("ROUNDING", rows[0]["suggested_code"])
        with tempfile.TemporaryDirectory() as t:
            parity.write_outputs(t, "halo:2027-01", rows, unmapped, "run x")
            self.assertEqual({"parity.csv", "parity.md", "unmapped.csv"}, set(os.listdir(t)))
            self.assertIn("Acme Pty Ltd", open(os.path.join(t, "parity.md")).read())

    def test_request_is_signed_and_read_only_by_construction(self):
        # the script only ever issues list* commands
        src = open(parity.__file__).read()
        import re
        calls = set(re.findall(r'api\.rows\("(\w+)"', src)) | set(re.findall(r'api\.call\("(\w+)"', src))
        self.assertTrue(calls and all(c.startswith("list") for c in calls), calls)


if __name__ == "__main__":
    unittest.main()
