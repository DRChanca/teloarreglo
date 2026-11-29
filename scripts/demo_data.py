#!/usr/bin/env python3
"""Demo data (#94): accounts for the 20 unclaimed catalogue profiles, 12 clients and three months of history.

By default it only prints the plan (dry run, no network). --apply writes it to the presentation project (or the
local stack with --local) after you confirm the target; --reset removes only what this script created. Every id is
a uuid5 of this script's namespace, so repeating --apply never duplicates anything.

Catalogue profile 0 (the demo account that already has an owner) is never touched. The common password is read from
DEMO_PASSWORD (.env or environment) and never printed or written anywhere else.
"""
import argparse
import datetime
import json
import math
import random
import subprocess
import sys
import unicodedata
import urllib.parse
import uuid
from decimal import ROUND_HALF_UP, Decimal
from zoneinfo import ZoneInfo

import demo_content as content
from configuration import ROOT, configuration
from contract_identity import Api
from prepare_catalogue import profiles as catalogue_profiles

NAMESPACE = uuid.UUID("c1779400-0000-4000-8000-000000000094")
MADRID = ZoneInfo("Europe/Madrid")
DOMAIN = "teloarreglo.test"
FIRST_PHONE = 34600000000
# Replaced by the loader with the oldest administrator of the target project (resolutions need one).
ADMINISTRATOR = "00000000-0000-4000-8000-00000000ad00"
ASSISTANT_PLAN = {3, 10, 15}
PRO_PLAN = {1, 4, 6, 13, 16, 18}
APPOINTMENTS_PER_PLAN = {"assistant": 9, "pro": 6, "free": 3}
INQUIRIES_PER_PLAN = {"assistant": 3, "pro": 2, "free": 1}
# Minutes until the professional answers a first message, by plan (the Asistente makes answering faster).
REPLY_MINUTES = {"assistant": (3, 25), "pro": (10, 90), "free": (30, 400)}
HISTORY_DAYS = 90
INTEGRATED_SHARE = 0.7
# Same order as private.demo_tables() (#94 migration).
TABLES = ("public.conversations", "public.chat_messages", "public.conversation_reads", "public.appointments",
          "public.appointment_proposals", "public.agenda_reservations", "public.appointment_payments",
          "public.reviews", "private.review_sources", "public.incidents", "public.warranty_claims",
          "public.warranty_claim_evidence", "public.payment_movements", "private.search_appearances")
AGENDA = [{"weekday": d, "start": "08:00", "end": "14:00"} for d in range(1, 6)] + \
         [{"weekday": d, "start": "15:00", "end": "20:00"} for d in range(1, 6)] + \
         [{"weekday": 6, "start": "09:00", "end": "14:00"}]


def demo_id(*parts):
    return str(uuid.uuid5(NAMESPACE, ":".join(map(str, parts))))


def protection_cents(work_cents):
    """Copy of private.protection_cents (source of truth: supabase/migrations/20261129100000_protection.sql):
    5 % rounded, between 1,50 € and 50 €. Change it there first, then here."""
    if work_cents <= 0:
        return 0
    return min(max(int((Decimal(work_cents) * Decimal("0.05")).quantize(Decimal(1), ROUND_HALF_UP)), 150), 5000)


def ascii_word(text):
    return unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode().lower()


def email_of(name):
    tokens = name.split()
    return f"{ascii_word(tokens[0])}.{ascii_word(tokens[-2])}@{DOMAIN}"


def ts(moment):
    return moment.astimezone(MADRID).isoformat()


def plan_of(index):
    return "assistant" if index in ASSISTANT_PLAN else "pro" if index in PRO_PLAN else "free"


def home(rng, street_key):
    street, locality, code, lat, lng = content.STREETS[street_key]
    number, floor, door = str(rng.randint(2, 98)), f"{rng.randint(1, 7)}.º", rng.choice("ABCD")
    return {
        "address": f"{street}, {number}, {floor} {door}, {locality}",
        "parts": {"street": street, "number": number, "floor": floor, "door": door, "locality": locality},
        "lat": round(lat + rng.uniform(-0.0006, 0.0006), 6), "lng": round(lng + rng.uniform(-0.0006, 0.0006), 6),
        "ine_code": code,
    }


def build_accounts(rng, catalogue):
    accounts = []
    for index in range(1, 21):
        name, street = content.PROFESSIONALS[index]
        profile_id, profile = catalogue[index]
        accounts.append({"id": demo_id("account", "professional", index), "role": "professional", "name": name,
                         "email": email_of(name), "profile_id": profile_id, "business": profile["name"],
                         "trade": profile["trade"], "coverage": [z["code"] for z in profile["coverage"]],
                         "plan": plan_of(index), "home": home(rng, street)})
    for index, (name, street) in enumerate(content.CLIENTS, 1):
        accounts.append({"id": demo_id("account", "client", index), "role": "client", "name": name,
                         "email": email_of(name), "home": home(rng, street)})
    for number, account in enumerate(accounts):
        account["phone"] = f"+{FIRST_PHONE + number}"
    if len({a["email"] for a in accounts}) != len(accounts):
        raise ValueError("Demo e-mails must be unique")
    return accounts


def clients_for(rng, professional, clients):
    covered = [c for c in clients if c["home"]["ine_code"] in professional["coverage"]]
    nearby = []
    if content.CENTRAL & set(professional["coverage"]):
        nearby = [c for c in clients if c not in covered and c["home"]["ine_code"] in content.CENTRAL]
        rng.shuffle(nearby)
    rng.shuffle(covered)
    return covered + nearby


def spaced_days(rng, count):
    """Distinct days (days before the anchor, 3..HISTORY_DAYS) at least three days apart, newest last."""
    span = HISTORY_DAYS - 3 - 3 * (count - 1)
    picks = sorted(rng.sample(range(span), count))
    return sorted((HISTORY_DAYS - (p + 3 * i)) for i, p in enumerate(picks))[::-1]


class History:
    def __init__(self, anchor, rng):
        self.cutoff = datetime.datetime.combine(anchor, datetime.time(), MADRID)
        self.anchor, self.rng = anchor, rng
        self.rows = {t: [] for t in TABLES}
        self.last_message = {}

    def at(self, days_before, hour, minute=0):
        day = self.anchor - datetime.timedelta(days=days_before)
        return datetime.datetime.combine(day, datetime.time(hour, minute), MADRID)

    def minutes(self, low, high):
        return datetime.timedelta(minutes=self.rng.randint(low, high))

    def waking(self, moment):
        """People confirm and write between 8:00 and 22:00; later moments move to the next morning."""
        local = moment.astimezone(MADRID)
        if 8 <= local.hour < 22:
            return moment
        day = local.date() + datetime.timedelta(days=1 if local.hour >= 22 else 0)
        return datetime.datetime.combine(day, datetime.time(8, self.rng.randint(5, 55)), MADRID)

    def conversation(self, professional, client, created):
        cid = demo_id("conversation", professional["profile_id"], client["id"])
        self.rows["public.conversations"].append({
            "id": cid, "profile_id": professional["profile_id"], "client_id": client["id"],
            "professional_id": professional["id"], "name": professional["business"], "created_at": ts(created)})
        return cid

    def message(self, conversation, author, body, created):
        if created >= self.cutoff:
            return None
        mid = demo_id("message", conversation, len([m for m in self.rows["public.chat_messages"]
                                                    if m["conversation_id"] == conversation]))
        self.rows["public.chat_messages"].append({
            "id": mid, "conversation_id": conversation, "author_id": author, "request_id": demo_id("request", mid),
            "body": body, "created_at": ts(created)})
        self.last_message[conversation] = max(self.last_message.get(conversation, created), created)
        return mid

    def reads(self, conversations):
        for cid, (professional, client) in conversations.items():
            last = ts(self.last_message[cid])
            for user in (professional, client):
                self.rows["public.conversation_reads"].append({
                    "conversation_id": cid, "user_id": user, "last_read_at": last, "last_delivered_at": last})


def schedule(rng, accounts):
    """Who hires whom and when: one entry per appointment, plus the conversations that end without one."""
    professionals = [a for a in accounts if a["role"] == "professional"]
    clients = [a for a in accounts if a["role"] == "client"]
    jobs, inquiries = [], []
    for professional in professionals:
        plan = professional["plan"]
        count = APPOINTMENTS_PER_PLAN[plan]
        candidates = clients_for(rng, professional, clients)
        hired = candidates[:min(len(candidates), count)]
        inquiries += [(professional, c) for c in candidates[len(hired):len(hired) + INQUIRIES_PER_PLAN[plan]]]
        scenarios = content.SCENARIOS[professional["trade"]]
        used = {}
        for number, days_before in enumerate(spaced_days(rng, count)):
            client = hired[number % len(hired)]
            # A repeat client comes back for something else.
            fresh = [i for i in range(len(scenarios)) if i not in used.setdefault(client["id"], set())]
            scenario = rng.choice(fresh or range(len(scenarios)))
            used[client["id"]].add(scenario)
            jobs.append({"professional": professional, "client": client, "days_before": days_before,
                         "scenario": scenario, "hour": rng.choice((9, 10, 11, 12, 16, 17))})
    jobs.sort(key=lambda j: (-j["days_before"], j["professional"]["profile_id"]))
    for number, job in enumerate(jobs):
        job["number"] = number
    integrated = set(rng.sample(range(len(jobs)), round(INTEGRATED_SHARE * len(jobs))))
    for job in jobs:
        job["mode"] = "integrated" if job["number"] in integrated else "direct"
        job["role"] = "regular"
        job["no_answer"] = rng.random() < 0.1
    assign_special_jobs(jobs)
    return jobs, inquiries


def assign_special_jobs(jobs):
    def pick(test, prefer_trade=None):
        found = [j for j in jobs if j["mode"] == "integrated" and j["role"] == "regular" and test(j)]
        found.sort(key=lambda j: (j["professional"]["trade"] != prefer_trade, j["number"]))
        if not found:
            raise ValueError("The schedule has no appointment for a special case; change the seed")
        found[0]["role"] = "special"
        return found[0]
    absence = pick(lambda j: j["professional"]["plan"] == "free" and 8 <= j["days_before"] <= 30, "electrical")
    absence["case"] = "absence"
    for case, trade in (("warranty_paid", "plumbing"), ("warranty_rejected", "painting")):
        job = pick(lambda j: 17 <= j["days_before"] <= 40, trade)
        job["case"], job["no_answer"] = case, False


def materialize(anchor, rng, accounts, jobs, inquiries):
    history = History(anchor, rng)
    conversations = {}
    previous_end = {}
    for job in jobs:
        professional, client = job["professional"], job["client"]
        scenario = content.SCENARIOS[professional["trade"]][job["scenario"]]
        plan = professional["plan"]
        duration = scenario["minutes"]
        hour = 9 if duration > 300 else min(job["hour"], 20 - math.ceil(duration / 60))
        start = history.at(job["days_before"], hour)
        end = start + datetime.timedelta(minutes=duration)
        key = (professional["profile_id"], client["id"])
        contact = history.at(job["days_before"] + rng.randint(2, 4), rng.randint(9, 21), rng.randint(0, 59))
        contact = history.waking(max(contact, previous_end.get(key, contact) + datetime.timedelta(hours=2)))
        if key not in conversations:
            cid = history.conversation(professional, client, contact)
            conversations[key] = cid
        cid = conversations[key]
        opening = scenario["open"] if key not in previous_end else "Hola de nuevo. " + scenario["open"].split(". ", 1)[-1]
        t = contact
        history.message(cid, client["id"], opening, t)
        t = history.waking(t + history.minutes(*REPLY_MINUTES[plan]))
        history.message(cid, professional["id"], scenario["ask"], t)
        t = history.waking(t + history.minutes(5, 60))
        history.message(cid, client["id"], scenario["detail"], t)
        requested = t + history.minutes(2, 6)
        t = history.waking(requested + history.minutes(*REPLY_MINUTES[plan]))
        history.message(cid, professional["id"], scenario["offer"], t)
        proposed = t + history.minutes(1, 3)
        confirmed = history.waking(proposed + history.minutes(10, 120))
        if confirmed >= start - datetime.timedelta(hours=1):
            raise ValueError("Schedule leaves no time to confirm an appointment")
        appointment(history, job, cid, scenario, start, end, requested, proposed, confirmed)
        previous_end[key] = datetime.datetime.fromisoformat(history.rows["public.appointments"][-1]["completed_at"])
        conversations[key] = cid
    upcoming_visits(history, jobs, conversations)
    for professional, client in inquiries:
        question, answer, close = content.INQUIRIES[professional["trade"]]
        contact = history.at(rng.randint(3, HISTORY_DAYS - 5), rng.randint(9, 21), rng.randint(0, 59))
        cid = history.conversation(professional, client, contact)
        conversations[(professional["profile_id"], client["id"])] = cid
        t = contact
        history.message(cid, client["id"], question, t)
        t = history.waking(t + history.minutes(*REPLY_MINUTES[professional["plan"]]))
        history.message(cid, professional["id"], answer, t)
        history.message(cid, client["id"], close, history.waking(t + history.minutes(10, 240)))
    history.reads({cid: (demo_owner(accounts, key[0]), key[1]) for key, cid in conversations.items()})
    search_appearances(history, accounts)
    return history.rows


def upcoming_visits(history, jobs, conversations):
    """One confirmed visit in the next days for each Pro Asistente professional, with a client it already served, so
    the confirmación de visita («¿Estarás en casa?» two hours before) can be shown live. Agreed before the anchor;
    only its start lies ahead. Its own random stream keeps the rest of the plan unchanged."""
    rng = random.Random(9401)
    served = {}
    for job in jobs:
        if job["professional"]["plan"] == "assistant":
            served.setdefault(job["professional"]["profile_id"], (job["professional"], job["client"]))
    for number, (professional, client) in enumerate(served[k] for k in sorted(served)):
        cid = conversations[(professional["profile_id"], client["id"])]
        scenario = rng.choice(content.SCENARIOS[professional["trade"]])
        start = history.at(-(number + 1), (10, 12, 17)[number])
        end = start + datetime.timedelta(minutes=min(scenario["minutes"], 180))
        contact = max(history.at(2, 10 + number), history.last_message[cid] + datetime.timedelta(hours=1))
        history.message(cid, client["id"], "Hola de nuevo. " + scenario["open"].split(". ", 1)[-1], contact)
        offered = contact + datetime.timedelta(minutes=rng.randint(5, 25))
        history.message(cid, professional["id"], scenario["offer"], offered)
        confirmed = offered + datetime.timedelta(minutes=rng.randint(10, 60))
        if confirmed >= history.cutoff:
            raise ValueError("An upcoming visit must be agreed before the anchor")
        aid = demo_id("appointment", "upcoming", number)
        pid = demo_id("proposal", aid)
        total, mode = scenario["cents"], "direct" if number == 2 else "integrated"
        protection = protection_cents(total) if mode == "integrated" else 0
        history.rows["public.appointments"].append({
            "id": aid, "conversation_id": cid, "profile_id": professional["profile_id"], "client_id": client["id"],
            "professional_id": professional["id"], "request_id": demo_id("request", aid), "problem": scenario["problem"],
            "problem_type": scenario["problem_type"], "requested_start": ts(start), "requested_end": ts(end),
            "address": client["home"]["address"],
            "latitude": client["home"]["lat"], "longitude": client["home"]["lng"], "version": 2, "stage": "confirmed",
            "created_at": ts(contact + datetime.timedelta(minutes=2)), "location_shared_at": ts(confirmed),
            "started_at": None, "done_at": None, "reminder_due_at": None, "close_due_at": None, "completed_at": None,
            "completion": None, "reminded_at": None})
        history.rows["public.appointment_proposals"].append({
            "id": pid, "appointment_id": aid, "author_id": professional["id"], "version": 1,
            "request_id": demo_id("request", pid), "scope": scenario["scope"], "start_at": ts(start), "end_at": ts(end),
            "duration_minutes": int((end - start).total_seconds() // 60), "amount_cents": total, "visit_fee_cents": None,
            "materials_included": professional["trade"] in ("plumbing", "painting", "cleaning"), "travel_included": True,
            "status": "accepted", "created_at": ts(offered), "decided_at": ts(confirmed)})
        history.rows["public.agenda_reservations"].append({
            "id": demo_id("reservation", aid), "profile_id": professional["profile_id"],
            "professional_id": professional["id"], "kind": "appointment", "during": f"[{ts(start)},{ts(end)})",
            "appointment_id": aid, "proposal_id": pid, "created_at": ts(confirmed)})
        integrated = mode == "integrated"
        history.rows["public.appointment_payments"].append({
            "appointment_id": aid, "proposal_id": pid, "client_id": client["id"], "professional_id": professional["id"],
            "request_id": demo_id("payment", aid), "mode": mode, "agreed_cents": total,
            "paid_cents": total if integrated else 0, "pending_cents": total if integrated else 0, "refunded_cents": 0,
            "delivered_cents": 0, "simulated": True, "created_at": ts(confirmed),
            "protection_paid_cents": protection, "protection_refunded_cents": 0})
        if integrated:
            for name, cents, concept in (("work", total, "work"), ("protection", protection, "protection")):
                history.rows["public.payment_movements"].append({
                    "id": demo_id("movement", aid, name), "appointment_id": aid, "kind": "paid", "amount_cents": cents,
                    "actor_id": client["id"], "created_at": ts(confirmed), "concept": concept, "warranty_claim_id": None})


def demo_owner(accounts, profile_id):
    return next(a["id"] for a in accounts if a.get("profile_id") == profile_id)


def appointment(history, job, cid, scenario, start, end, requested, proposed, confirmed):
    rng, professional, client = history.rng, job["professional"], job["client"]
    aid = demo_id("appointment", job["number"])
    pid = demo_id("proposal", aid)
    total, mode = scenario["cents"], job["mode"]
    protection = protection_cents(total) if mode == "integrated" else 0
    started = start + history.minutes(0, 10)
    done = end
    case = job.get("case")
    if case == "absence":
        started, done = start, end
        complaint = history.message(cid, client["id"], content.ABSENCE["message"], start + datetime.timedelta(hours=2))
        opened = done + datetime.timedelta(hours=3)
        decided = opened + datetime.timedelta(days=1)
        completed, completion = decided + datetime.timedelta(minutes=5), "administration"
    elif job["no_answer"]:
        completed, completion = done + datetime.timedelta(hours=48), "no_answer"
    else:
        completed, completion = history.waking(done + history.minutes(20, 180)), "client_confirmed"
    row = {
        "id": aid, "conversation_id": cid, "profile_id": professional["profile_id"], "client_id": client["id"],
        "professional_id": professional["id"], "request_id": demo_id("request", aid), "problem": scenario["problem"],
        "problem_type": scenario["problem_type"], "requested_start": ts(start), "requested_end": ts(end),
        "address": client["home"]["address"],
        "latitude": client["home"]["lat"], "longitude": client["home"]["lng"], "version": 5, "stage": "completed",
        "created_at": ts(requested), "location_shared_at": ts(confirmed), "started_at": ts(started),
        "done_at": ts(done), "reminder_due_at": ts(done + datetime.timedelta(hours=24)),
        "close_due_at": ts(done + datetime.timedelta(hours=48)), "completed_at": ts(completed),
        "completion": completion,
        "reminded_at": ts(done + datetime.timedelta(hours=24)) if completion == "no_answer" else None,
    }
    history.rows["public.appointments"].append(row)
    history.rows["public.appointment_proposals"].append({
        "id": pid, "appointment_id": aid, "author_id": professional["id"], "version": 2,
        "request_id": demo_id("request", pid), "scope": scenario["scope"], "start_at": ts(start), "end_at": ts(end),
        "duration_minutes": scenario["minutes"], "amount_cents": total, "visit_fee_cents": None,
        "materials_included": professional["trade"] in ("plumbing", "painting", "cleaning"), "travel_included": True,
        "status": "accepted", "created_at": ts(proposed), "decided_at": ts(confirmed)})
    history.rows["public.agenda_reservations"].append({
        "id": demo_id("reservation", aid), "profile_id": professional["profile_id"],
        "professional_id": professional["id"], "kind": "appointment", "during": f"[{ts(start)},{ts(end)})",
        "appointment_id": aid, "proposal_id": pid, "created_at": ts(confirmed)})
    payment = {"appointment_id": aid, "proposal_id": pid, "client_id": client["id"],
               "professional_id": professional["id"], "request_id": demo_id("payment", aid), "mode": mode,
               "agreed_cents": total, "paid_cents": 0, "pending_cents": 0, "refunded_cents": 0,
               "delivered_cents": 0, "simulated": True, "created_at": ts(confirmed),
               "protection_paid_cents": protection, "protection_refunded_cents": 0}
    history.rows["public.appointment_payments"].append(payment)
    movements = history.rows["public.payment_movements"]

    def move(name, kind, cents, actor, moment, concept="work", claim=None):
        movements.append({"id": demo_id("movement", aid, name), "appointment_id": aid, "kind": kind,
                          "amount_cents": cents, "actor_id": actor, "created_at": ts(moment), "concept": concept,
                          "warranty_claim_id": claim})
    if mode == "integrated":
        payment["paid_cents"] = total
        move("work", "paid", total, client["id"], confirmed)
        move("protection", "paid", protection, client["id"], confirmed, "protection")
        if case == "absence":
            payment["refunded_cents"], payment["protection_refunded_cents"] = total, protection
            move("protection-refund", "refunded", protection, ADMINISTRATOR, decided, "protection")
            move("compensation", "refunded", 1000, ADMINISTRATOR, decided, "compensation")
            move("refund", "refunded", total, ADMINISTRATOR, completed)
        else:
            payment["delivered_cents"] = total
            move("delivery", "delivered", total, client["id"] if completion == "client_confirmed" else None, completed)
    if case == "absence":
        history.rows["public.incidents"].append({
            "id": demo_id("incident", aid), "appointment_id": aid, "opened_by": client["id"],
            "request_id": demo_id("request", "incident", aid), "kind": "not_performed",
            "description": content.ABSENCE["description"], "status": "resolved", "appointment_stage": "done",
            "payment_mode": "integrated", "pending_cents": total, "delivered_cents": 0, "blocks_delivery": True,
            "created_at": ts(opened), "performance_decision": "not_performed",
            "performance_reason": content.ABSENCE["decision"], "performance_decided_by": ADMINISTRATOR,
            "performance_decided_at": ts(decided), "settlement": "refund", "settlement_refunded_cents": total,
            "settlement_delivered_cents": 0, "settlement_reason": content.ABSENCE["settlement"],
            "settled_by": ADMINISTRATOR, "settled_at": ts(completed), "resolved_at": ts(completed)})
        return
    if completion == "client_confirmed":
        thanks = history.waking(completed + history.minutes(10, 120))
        history.message(cid, client["id"], scenario["thanks"], thanks)
        history.message(cid, professional["id"], scenario["reply"], history.waking(thanks + history.minutes(10, 60)))
    if case in ("warranty_paid", "warranty_rejected"):
        warranty(history, job, cid, aid, total, completed, move)
    if rng.random() < 0.85:
        stars = rng.choices((5, 4, 3), weights=(6, 3, 1))[0]
        if case == "warranty_paid":
            stars = 3
        published = history.waking(completed + history.minutes(60, 1800))
        if published < history.cutoff:
            rid = demo_id("review", aid)
            history.rows["public.reviews"].append({
                "id": rid, "profile_id": professional["profile_id"], "stars": stars,
                "comment": rng.choice(content.REVIEWS[professional["trade"]][stars]), "created_at": ts(published)})
            history.rows["private.review_sources"].append({
                "review_id": rid, "appointment_id": aid, "author_id": client["id"],
                "request_id": demo_id("request", "review", aid)})


def warranty(history, job, cid, aid, total, completed, move):
    texts = content.WARRANTY["paid" if job["case"] == "warranty_paid" else "rejected"]
    client = job["client"]["id"]
    written = completed + datetime.timedelta(days=12)
    message = history.message(cid, client, texts["message"], written)
    opened = written + datetime.timedelta(minutes=10)
    resolved = opened + datetime.timedelta(days=2)
    amount = total // 2 if job["case"] == "warranty_paid" else 0
    claim = demo_id("warranty", aid)
    history.rows["public.warranty_claims"].append({
        "id": claim, "appointment_id": aid, "client_id": client, "professional_id": job["professional"]["id"],
        "request_id": demo_id("request", "warranty", aid), "description": texts["description"],
        "status": "resolved", "amount_cents": amount, "reason": texts["reason"], "resolved_by": ADMINISTRATOR,
        "resolved_at": ts(resolved), "created_at": ts(opened)})
    history.rows["public.warranty_claim_evidence"].append({
        "id": demo_id("warranty-evidence", aid), "claim_id": claim, "message_id": message,
        "message_author_id": client, "message_body": texts["message"], "message_created_at": ts(written),
        "created_at": ts(opened)})
    if amount:
        move("warranty", "refunded", amount, ADMINISTRATOR, resolved, "warranty", claim)


def search_appearances(history, accounts):
    base = {"free": 4, "pro": 12, "assistant": 16}
    rows = history.rows["private.search_appearances"]
    for account in accounts:
        if account["role"] != "professional":
            continue
        for days_before in range(HISTORY_DAYS, 0, -1):
            day = history.anchor - datetime.timedelta(days=days_before)
            factor = 0.6 if day.isoweekday() >= 6 else 1.0
            total = round(base[account["plan"]] * factor * history.rng.uniform(0.6, 1.4))
            by_trade = round(total * 0.45)
            for trade, count in (("", total - by_trade), (account["trade"], by_trade)):
                if count > 0:
                    rows.append({"profile_id": account["profile_id"], "day": day.isoformat(), "trade": trade,
                                 "appearances": count})


def build_plan(anchor):
    """The whole demo as data. Same anchor date, same plan: nothing depends on the clock or the target."""
    rng = random.Random(94)
    catalogue = catalogue_profiles()
    accounts = build_accounts(rng, catalogue)
    if any(a.get("profile_id") == catalogue[0][0] for a in accounts):
        raise ValueError("Catalogue profile 0 belongs to the demo account and is never touched")
    jobs, inquiries = schedule(rng, accounts)
    rows = materialize(anchor, rng, accounts, jobs, inquiries)
    professionals = [a for a in accounts if a["role"] == "professional"]
    return {
        "anchor": anchor.isoformat(),
        "administrator_placeholder": ADMINISTRATOR,
        "accounts": accounts,
        "owners": [{"profile_id": a["profile_id"], "owner_id": a["id"]} for a in professionals],
        "plans": [{"profile_id": a["profile_id"], "plan": a["plan"]} for a in professionals if a["plan"] != "free"],
        "rows": rows,
    }


def load_payload(plan):
    """What the server-side loader receives: no names, e-mails or passwords, only the rows to insert."""
    return {k: plan[k] for k in ("administrator_placeholder", "owners", "plans", "rows")}


def reset_selection(plan):
    """What --reset may delete: the plan's accounts (the server deletes only conversations between two of them, with
    what hangs from them), the profiles they claimed and the plan's search counters. Never the catalogue itself."""
    return {"accounts": [{"id": a["id"], "email": a["email"]} for a in plan["accounts"]],
            "owners": plan["owners"],
            "search_appearances": [{k: r[k] for k in ("profile_id", "day", "trade")}
                                   for r in plan["rows"]["private.search_appearances"]]}


def fund(plan):
    total = {"protection": 0, "refunded": 0, "warranty": 0, "compensation": 0}
    for m in plan["rows"]["public.payment_movements"]:
        if m["concept"] == "protection":
            total["protection" if m["kind"] == "paid" else "refunded"] += m["amount_cents"]
        elif m["concept"] in ("warranty", "compensation"):
            total[m["concept"]] += m["amount_cents"]
    return total


def dry_run_text(plan):
    out = [f"Datos de demostración (#94), fecha de referencia {plan['anchor']}", "", "Cuentas:"]
    for a in plan["accounts"]:
        extra = f" · {a['business']} · plan {a['plan']}" if a["role"] == "professional" else ""
        out.append(f"  {a['role']:<12} {a['name']:<28} {a['email']:<34} {a['phone']}  {a['home']['address']}{extra}")
    payments = plan["rows"]["public.appointment_payments"]
    integrated = sum(p["mode"] == "integrated" for p in payments)
    f = fund(plan)
    out += ["", "Filas:"] + [f"  {t:<34} {len(r)}" for t, r in plan["rows"].items()] + [
        "", f"Citas: {len(payments)} · pago integrado {integrated} ({round(100 * integrated / len(payments))} %)",
        f"Protección cobrada {f['protection'] / 100:.2f} € · devuelta {f['refunded'] / 100:.2f} € · "
        f"garantías {f['warranty'] / 100:.2f} € · compensaciones {f['compensation'] / 100:.2f} €",
        "", "Prueba en seco: no se ha conectado con ningún proyecto. Usa --apply para escribir."]
    return "\n".join(out)


# ---------------------------------------------------------------- writing to a project


class Target:
    """A Supabase project reached with its service key (Auth admin API + PostgREST)."""

    def __init__(self, url, service_key, publishable_key):
        self.url = url.rstrip("/")
        self.admin = Api(self.url, service_key)
        self.public = Api(self.url, publishable_key)
        self.service_key = service_key

    @property
    def host(self):
        return urllib.parse.urlparse(self.url).hostname

    @property
    def is_local(self):
        return self.host in ("127.0.0.1", "localhost")

    def rpc(self, name, body, token=None):
        return (self.public if token else self.admin).request(f"/rest/v1/rpc/{name}", body, token or self.service_key)

    def user(self, user_id):
        return self.admin.request(f"/auth/v1/admin/users/{user_id}", token=self.service_key, method="GET")

    def create_user(self, body):
        return self.admin.request("/auth/v1/admin/users", body, self.service_key)

    def update_user(self, user_id, body):
        return self.admin.request(f"/auth/v1/admin/users/{user_id}", body, self.service_key, method="PUT")

    def delete_user(self, user_id):
        return self.admin.request(f"/auth/v1/admin/users/{user_id}", token=self.service_key, method="DELETE")

    def sign_in(self, email, password):
        return self.public.request("/auth/v1/token?grant_type=password", {"email": email, "password": password})


def confirm_target(target, ask=input):
    """A remote project is written only after typing its host exactly; the local stack needs no confirmation."""
    if target.is_local:
        return True
    print(f"Proyecto destino: {target.url}")
    answer = ask(f"Escribe «{target.host}» para confirmar que quieres modificar este proyecto: ")
    return answer.strip() == target.host


def ensure_account(target, account, password):
    body = {"email": account["email"], "password": password, "email_confirm": True,
            "user_metadata": {"demo": "teloarreglo-94"}}
    code, user = target.user(account["id"])
    if code == 200:
        if (user or {}).get("email") != account["email"]:
            raise SystemExit(f"La cuenta {account['id']} existe con otro correo; no se modifica")
        code, _ = target.update_user(account["id"], {"password": password, "email_confirm": True})
    else:
        code, _ = target.create_user(dict(body, id=account["id"]))
    if code not in (200, 201):
        raise SystemExit(f"No se pudo preparar la cuenta {account['email']} (HTTP {code})")


def account_details(target, account, password):
    code, session = target.sign_in(account["email"], password)
    if code != 200:
        raise SystemExit(f"No se pudo entrar con {account['email']} (HTTP {code})")
    token = session["access_token"]
    h = account["home"]
    calls = [("set_account_name", {"p_name": account["name"]}),
             ("set_home_address", {"p_address": h["address"], "p_lat": h["lat"], "p_lng": h["lng"],
                                   "p_source": "pin", "p_parts": h["parts"]}),
             ("set_contact_phone", {"p_phone": account["phone"]})]
    if account["role"] == "professional":
        calls.append(("save_agenda", {"p_default_duration_minutes": 60, "p_windows": AGENDA}))
    for name, body in calls:
        code, _ = target.rpc(name, body, token)
        if code != 200:
            raise SystemExit(f"{name} falló para {account['email']} (HTTP {code})")
    target.public.request("/auth/v1/logout?scope=local", token=token)


def apply(target, plan, password, ask=input):
    if not confirm_target(target, ask):
        print("Sin confirmación: no se ha escrito nada.")
        return None
    for account in plan["accounts"]:
        ensure_account(target, account, password)
    code, inserted = target.rpc("demo_data_load", {"p_plan": load_payload(plan)})
    if code != 200:
        raise SystemExit(f"demo_data_load falló (HTTP {code}); la base no ha cambiado")
    for account in plan["accounts"]:
        account_details(target, account, password)
    return inserted


def reset(target, plan, ask=input):
    if not confirm_target(target, ask):
        print("Sin confirmación: no se ha borrado nada.")
        return None
    selection = reset_selection(plan)
    code, deleted = target.rpc("demo_data_reset", {"p_selection": selection})
    if code != 200:
        raise SystemExit(f"demo_data_reset falló (HTTP {code}); quizá alguien usó las cuentas de demo durante la "
                         "presentación y hay filas nuevas que dependen de ellas")
    removed, kept = 0, []
    for account in selection["accounts"]:
        code, user = target.user(account["id"])
        if code == 200 and (user or {}).get("email") == account["email"]:
            code, _ = target.delete_user(account["id"])
            if code == 200:
                removed += 1
            else:
                kept.append(account["email"])
    if kept:
        print("No se pudieron borrar (tienen datos con cuentas que no son de demo): " + ", ".join(kept))
    return dict(deleted or {}, accounts=removed)


def local_target():
    import os
    status = json.loads(subprocess.check_output(
        [os.environ.get("SUPABASE_BIN", "supabase"), "status", "--output", "json"], cwd=ROOT, text=True,
        stderr=subprocess.DEVNULL))
    target = Target(status["API_URL"], status["SERVICE_ROLE_KEY"], status["PUBLISHABLE_KEY"])
    if not target.is_local:
        raise SystemExit("--local solo admite la pila local (loopback)")
    return target


def presentation_target(config):
    url, key = config.get("PRESENTATION_SUPABASE_URL"), config.get("PRESENTATION_SUPABASE_SERVICE_ROLE_KEY")
    publishable = config.get("PRESENTATION_SUPABASE_PUBLISHABLE_KEY")
    if not (url and key and publishable):
        raise SystemExit("Faltan PRESENTATION_SUPABASE_URL, PRESENTATION_SUPABASE_PUBLISHABLE_KEY o "
                         "PRESENTATION_SUPABASE_SERVICE_ROLE_KEY en .env")
    return Target(url, key, publishable)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    action = parser.add_mutually_exclusive_group()
    action.add_argument("--apply", action="store_true", help="write the plan after confirming the target project")
    action.add_argument("--reset", action="store_true", help="delete only what this script created")
    parser.add_argument("--local", action="store_true", help="use the local stack (supabase status) instead of .env")
    parser.add_argument("--anchor", type=datetime.date.fromisoformat,
                        help="reference date of the history (default: today in Madrid)")
    parser.add_argument("--json", action="store_true", help="print the full plan as JSON (dry run)")
    args = parser.parse_args(argv)
    anchor = args.anchor or datetime.datetime.now(MADRID).date()
    plan = build_plan(anchor)
    if not (args.apply or args.reset):
        print(json.dumps(plan, ensure_ascii=False, indent=1, sort_keys=True) if args.json else dry_run_text(plan))
        return 0
    config = configuration()
    target = local_target() if args.local else presentation_target(config)
    if args.reset:
        result = reset(target, plan)
    else:
        password = config.get("DEMO_PASSWORD", "")
        if len(password) < 8:
            raise SystemExit("Define DEMO_PASSWORD (8 caracteres o más) en .env antes de --apply")
        result = apply(target, plan, password)
    if result is None:
        return 1
    print(json.dumps(result, ensure_ascii=False, indent=1, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
