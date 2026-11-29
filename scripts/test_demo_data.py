#!/usr/bin/env python3
"""Offline tests of the demo data script (#94): plan, reset selection and target confirmation. No network."""
import datetime
import json
import pathlib
import re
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


def catalogue_problem_types():
    """The codes of private.problem_types() (#104), read from its migration: SQL keeps the only list."""
    sql = (pathlib.Path(__file__).resolve().parent.parent / "supabase/migrations/20261129500000_problem_type.sql").read_text()
    body = sql.split("create function private.problem_types()", 1)[1].split("$$", 2)[1]
    return set(re.findall(r"'([a-z]+\.[a-z_]+)'", body))


def adjusted_rating(rating, reviews):
    """Decision #98: the mean the profile would have with 3 more reviews of 4 stars."""
    return (3 * 4 + (rating or 0) * reviews) / (3 + reviews)


class ProblemTypes(unittest.TestCase):
    def test_every_scenario_and_demo_appointment_carries_a_catalogue_type_of_its_trade(self):
        types = catalogue_problem_types()
        self.assertEqual(len(types), 25)
        for trade, scenarios in demo_data.content.SCENARIOS.items():
            self.assertTrue(all(s["problem_type"] in types and s["problem_type"].startswith(trade + ".")
                                for s in scenarios), trade)
        plan = demo_data.build_plan(ANCHOR)
        trades = {a["profile_id"]: a["trade"] for a in plan["accounts"] if a["role"] == "professional"}
        for a in plan["rows"]["public.appointments"]:
            self.assertIn(a["problem_type"], types)
            self.assertEqual(a["problem_type"].split(".")[0], trades[a["profile_id"]])

    def test_experience_reverses_the_order_by_adjusted_rating_at_least_once(self):
        plan = demo_data.build_plan(ANCHOR)
        rows = plan["rows"]
        stars = {}
        for r in rows["public.reviews"]:
            stars.setdefault(r["profile_id"], []).append(r["stars"])
        # Review eligibility is not "enabled" when a dispute about the work was not ruled as performed.
        disputed = {i["appointment_id"] for i in rows["public.incidents"]
                    if i["kind"] != "quality" and i.get("performance_decision") != "performed"}
        experience = {}
        for a in rows["public.appointments"]:
            if a["stage"] == "completed" and a["id"] not in disputed:
                key = (a["profile_id"], a["problem_type"])
                experience[key] = experience.get(key, 0) + 1
        professionals = [a for a in plan["accounts"] if a["role"] == "professional"]
        reversals = []
        for problem_type in catalogue_problem_types():
            trade = problem_type.split(".")[0]
            ranked = []
            for p in professionals:
                if p["trade"] != trade:
                    continue
                s = stars.get(p["profile_id"], [])
                base = adjusted_rating(round(sum(s) / len(s), 2) if s else None, len(s))
                score = base + 0.2 * min(experience.get((p["profile_id"], problem_type), 0), 3)
                ranked.append((round(base, 2), round(score, 2), p["name"]))
            reversals += [(problem_type, a[2], b[2]) for a in ranked for b in ranked if a[0] > b[0] and b[1] > a[1]]
        self.assertTrue(reversals, "the demo should show experience changing the recommendation order")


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
