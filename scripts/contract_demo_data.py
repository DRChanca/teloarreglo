#!/usr/bin/env python3
"""Check the demo data (#94) on the LOCAL stack after `demo_data.py --apply --local`. Loopback only.

Signs in as every demo account with DEMO_PASSWORD and reads what the app reads: name, casa and teléfono de contacto,
plan, Estadísticas (Pro) and Analíticas (Pro Asistente). Reads the Cuadro de ingresos (fondo de Protección and
admin_revenue, #93) as a temporary administrator, checks that a second load inserts nothing and that catalogue
profile 0 kept its owner.
"""
import argparse
import datetime
import json
import os
import re
import secrets
import subprocess
import unittest

import demo_data
from configuration import ROOT, configuration


def status():
    return json.loads(subprocess.check_output(
        [os.environ.get("SUPABASE_BIN", "supabase"), "status", "--output", "json"], cwd=ROOT, text=True,
        stderr=subprocess.DEVNULL))


def database_container():
    workdir = os.environ.get("SUPABASE_WORKDIR", str(ROOT))
    config = open(os.path.join(workdir, "supabase", "config.toml")).read()
    return "supabase_db_" + re.search(r'^project_id\s*=\s*"([^"]+)"', config, re.M).group(1)


def sql(statement):
    return subprocess.run(
        ["docker", "exec", "-i", database_container(), "psql", "-U", "postgres", "-d", "postgres", "-X", "-q",
         "-tA", "-v", "ON_ERROR_STOP=1"], input=statement, text=True, check=True, capture_output=True).stdout.strip()


class DemoDataContract(unittest.TestCase):
    def session(self, account):
        code, session = target.sign_in(account["email"], password)
        self.assertEqual(code, 200, f"{account['email']} signs in with DEMO_PASSWORD")
        return session["access_token"]

    def read(self, name, token, body=None):
        code, value = target.rpc(name, body or {}, token)
        self.assertEqual(code, 200, name)
        return value

    def test_every_account_has_name_casa_and_contact_phone(self):
        for account in plan["accounts"]:
            with self.subTest(account=account["email"]):
                token = self.session(account)
                self.assertEqual(self.read("my_account_name", token), account["name"])
                home = self.read("home_address", token)
                home = home[0] if isinstance(home, list) else home
                self.assertEqual((home["address"], home["ine_code"]), (account["home"]["address"], account["home"]["ine_code"]),
                                 "the casa lies inside its concejo")
                self.assertEqual(self.read("my_contact_phone", token), account["phone"])

    def test_plans_statistics_and_analytics_are_not_empty(self):
        professionals = [a for a in plan["accounts"] if a["role"] == "professional"]
        self.assertEqual(sorted(a["plan"] for a in professionals).count("pro"), 6)
        appointments = 0
        for account in professionals:
            with self.subTest(account=account["email"]):
                token = self.session(account)
                self.assertEqual(self.read("my_subscription", token)["plan"], account["plan"])
                if account["plan"] == "free":
                    self.assertEqual(target.rpc("my_statistics", {}, token)[0] // 100, 4, "Gratis has no Estadísticas")
                    continue
                statistics = self.read("my_statistics", token)
                self.assertGreater(statistics["search_appearances"], 0)
                appointments += statistics["appointments"]
                if account["plan"] == "assistant":
                    analytics = self.read("my_business_analytics", token)
                    self.assertGreater(sum(m["integrated_cents"] + m["direct_cents"] for m in analytics["months"]), 0)
                    self.assertGreater(analytics["average_cents"], 0)
                    self.assertGreater(analytics["conversion"]["with_appointment"], 0)
                    self.assertTrue(analytics["top_trades"] and analytics["top_concejos"])
                    self.assertIsNotNone(analytics["response"]["own_band"])
        self.assertGreater(appointments, 0, "this month's appointments show in Estadísticas")

    def test_revenue_figures_are_not_empty(self):
        credentials = {"email": f"demo-admin-{secrets.token_hex(6)}@example.org", "password": secrets.token_urlsafe(24)}
        code, user = target.create_user(dict(credentials, email_confirm=True))
        self.assertIn(code, (200, 201))
        try:
            sql(f"insert into private.administrators(user_id) values ('{user['id']}');")
            code, session = target.sign_in(credentials["email"], credentials["password"])
            self.assertEqual(code, 200)
            fund = self.read("admin_protection_fund", session["access_token"])
            self.assertGreater(fund["charged_cents"], 0)
            self.assertGreater(fund["warranty_cents"], 0)
            self.assertGreater(fund["compensation_cents"], 0)
            code, revenue = target.rpc("admin_revenue", {}, session["access_token"])
            self.assertEqual(code, 200, "Cuadro de ingresos (#93)")
            self.assertGreaterEqual(revenue["plans"]["pro"]["subscribers"], 6)
            self.assertGreaterEqual(revenue["plans"]["assistant"]["subscribers"], 3)
            self.assertGreater(revenue["mrr_cents"], 0)
            self.assertGreater(revenue["payments"]["integrated_count"], revenue["payments"]["direct_count"])
            self.assertGreater(revenue["payments"]["app_volume_cents"], 0)
        finally:
            sql(f"delete from private.administrators where user_id = '{user['id']}';")
            target.delete_user(user["id"])

    def test_a_second_load_inserts_nothing_and_profile_zero_keeps_its_owner(self):
        profile_zero = demo_data.catalogue_profiles()[0][0]
        owner = sql(f"select owner_id from private.professional_profiles where id = '{profile_zero}';")
        code, inserted = target.rpc("demo_data_load", {"p_plan": demo_data.load_payload(plan)})
        self.assertEqual(code, 200)
        self.assertEqual(sum(inserted.values()), 0)
        self.assertEqual(sql(f"select owner_id from private.professional_profiles where id = '{profile_zero}';"), owner)
        self.assertNotIn(owner, {a["id"] for a in plan["accounts"]})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--local", action="store_true", required=True)
    parser.add_argument("--anchor", type=datetime.date.fromisoformat, help="same date used with --apply")
    args = parser.parse_args()
    config = status()
    target = demo_data.Target(config["API_URL"], config["SERVICE_ROLE_KEY"], config["PUBLISHABLE_KEY"])
    if not target.is_local:
        raise SystemExit("The demo data check requires the local stack; it never reads a remote project")
    password = configuration().get("DEMO_PASSWORD", "")
    if not password:
        raise SystemExit("DEMO_PASSWORD is not set")
    plan = demo_data.build_plan(args.anchor or datetime.datetime.now(demo_data.MADRID).date())
    result = unittest.TextTestRunner(verbosity=2).run(
        unittest.defaultTestLoader.loadTestsFromTestCase(DemoDataContract))
    raise SystemExit(0 if result.wasSuccessful() else 1)
