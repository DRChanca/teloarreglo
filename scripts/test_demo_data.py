#!/usr/bin/env python3
"""Offline tests of the demo data script (#94): plan, reset selection and target confirmation. No network."""
import datetime
import json
import unittest

import demo_data

ANCHOR = datetime.date(2026, 11, 29)


class DryRun(unittest.TestCase):
    def test_two_dry_runs_print_exactly_the_same_plan(self):
        first = demo_data.dry_run_text(demo_data.build_plan(ANCHOR))
        second = demo_data.dry_run_text(demo_data.build_plan(ANCHOR))
        self.assertEqual(first, second)
        self.assertNotIn("password", first.lower())

    def test_the_plan_tells_the_story_the_spec_asks_for(self):
        plan = demo_data.build_plan(ANCHOR)
        accounts = plan["accounts"]
        self.assertEqual(sum(a["role"] == "professional" for a in accounts), 20)
        self.assertEqual(sum(a["role"] == "client" for a in accounts), 12)
        self.assertTrue(all(a["email"].endswith("@teloarreglo.test") for a in accounts))
        self.assertEqual(accounts[0]["phone"], "+34600000000")
        self.assertEqual(accounts[-1]["phone"], "+34600000031")
        self.assertEqual(sorted(p["plan"] for p in plan["plans"]), ["assistant"] * 3 + ["pro"] * 6)
        payments = plan["rows"]["public.appointment_payments"]
        integrated = sum(p["mode"] == "integrated" for p in payments)
        self.assertAlmostEqual(integrated / len(payments), 0.7, delta=0.01)
        claims = plan["rows"]["public.warranty_claims"]
        self.assertEqual(sorted(c["amount_cents"] > 0 for c in claims), [False, True])
        concepts = [m["concept"] for m in plan["rows"]["public.payment_movements"]]
        self.assertEqual(concepts.count("compensation"), 1)
        cutoff = "2026-11-29T00:00:00+01:00"
        times = [r["created_at"] for t in plan["rows"].values() for r in t if "created_at" in r]
        self.assertTrue(all(datetime.datetime.fromisoformat(t) < datetime.datetime.fromisoformat(cutoff) for t in times))
        first = datetime.datetime.fromisoformat(min(times))
        self.assertGreater(first, datetime.datetime.fromisoformat(cutoff) - datetime.timedelta(days=100))


    def test_pro_asistente_professionals_have_confirmed_visits_in_the_next_days(self):
        plan = demo_data.build_plan(ANCHOR)
        assistant = {p["profile_id"] for p in plan["plans"] if p["plan"] == "assistant"}
        rows = plan["rows"]
        upcoming = [a for a in rows["public.appointments"] if a["stage"] == "confirmed"]
        self.assertEqual(sorted(a["profile_id"] for a in upcoming), sorted(assistant),
                         "one confirmed visit for each Pro Asistente professional, so visit confirmation can be shown")
        starts = {r["appointment_id"]: r["during"][1:].split(",")[0] for r in rows["public.agenda_reservations"]}
        anchor = datetime.datetime(2026, 11, 29, tzinfo=demo_data.MADRID)
        for a in upcoming:
            start = datetime.datetime.fromisoformat(starts[a["id"]])
            self.assertTrue(anchor + datetime.timedelta(days=1) <= start < anchor + datetime.timedelta(days=4), start)
            self.assertIsNone(a["started_at"])
            self.assertIsNone(a["completed_at"])
        payments = {p["appointment_id"]: p for p in rows["public.appointment_payments"]}
        for a in upcoming:
            p = payments[a["id"]]
            if p["mode"] == "integrated":
                self.assertEqual((p["paid_cents"], p["pending_cents"], p["delivered_cents"]), (p["agreed_cents"], p["agreed_cents"], 0))


class Reset(unittest.TestCase):
    def test_reset_selects_only_what_the_plan_created_and_never_profile_zero(self):
        plan = demo_data.build_plan(ANCHOR)
        selection = demo_data.reset_selection(plan)
        profile_zero = demo_data.catalogue_profiles()[0][0]
        self.assertNotIn(profile_zero, json.dumps(selection))
        self.assertEqual(set(selection), {"accounts", "owners", "search_appearances"})
        planned = {a["id"] for a in plan["accounts"]}
        self.assertEqual({a["id"] for a in selection["accounts"]}, planned)
        self.assertTrue({o["owner_id"] for o in selection["owners"]} <= planned)
        conversations = plan["rows"]["public.conversations"]
        self.assertTrue(all({c["client_id"], c["professional_id"]} <= planned for c in conversations),
                        "the history lives in conversations between two demo accounts, which is what reset removes")
        demo_profiles = {o["profile_id"] for o in plan["owners"]}
        self.assertTrue(all(k["profile_id"] in demo_profiles for k in selection["search_appearances"]))


class FakeTarget:
    def __init__(self, url):
        self.url, self.calls = url, []
        self.host = url.split("//")[1].split(":")[0].split("/")[0]
        self.is_local = self.host in ("127.0.0.1", "localhost")

    def __getattr__(self, name):
        def record(*args, **kwargs):
            self.calls.append(name)
            return 200, {}
        return record


class Confirmation(unittest.TestCase):
    def test_a_remote_project_is_not_written_without_typing_its_host(self):
        plan = demo_data.build_plan(ANCHOR)
        for answer in ("", "s", "yes", "otro.supabase.co"):
            target = FakeTarget("https://abcdefgh.supabase.co")
            self.assertIsNone(demo_data.apply(target, plan, "secret-pass", ask=lambda _: answer))
            self.assertIsNone(demo_data.reset(target, plan, ask=lambda _: answer))
            self.assertEqual(target.calls, [])

    def test_typing_the_host_lets_the_writes_through(self):
        target = FakeTarget("https://abcdefgh.supabase.co")
        self.assertTrue(demo_data.confirm_target(target, ask=lambda _: "abcdefgh.supabase.co"))


if __name__ == "__main__":
    unittest.main()
