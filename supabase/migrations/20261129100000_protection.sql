-- Protección on every integrated payment (#91, ADR 0003, especificación «Actualización: modelo de ingresos»).
-- The client pays 5 % of the work (at least 150, at most 5000 cents) on top of the work; it stays with Teloarreglo in
-- the fondo de Protección and never enters what is delivered to the professional. Direct payment carries none.
-- The work balance keeps its invariant (paid = pending + refunded + delivered); Protección has its own pair of
-- totals, and payment movements say which concept they move.

-- The one place where the rule lives.
create function private.protection_cents(p_work_cents integer)
returns integer language sql immutable parallel safe set search_path = ''
as $$ select case when coalesce(p_work_cents, 0) <= 0 then 0
    else least(greatest(round(p_work_cents * 0.05)::integer, 150), 5000) end $$;
revoke all on function private.protection_cents(integer) from public, anon, authenticated;

-- What the client would pay in Protección if it confirms this proposal with integrated payment.
alter table public.appointment_proposals add column protection_cents integer not null
    generated always as (private.protection_cents(greatest(amount_cents, coalesce(visit_fee_cents, 0)))) stored;

-- Protección held = paid − refunded. Direct payments never carry it.
alter table public.appointment_payments
    add column protection_paid_cents integer not null default 0 check (protection_paid_cents >= 0),
    add column protection_refunded_cents integer not null default 0 check (protection_refunded_cents >= 0),
    add constraint appointment_payments_protection_balance check (protection_refunded_cents <= protection_paid_cents),
    add constraint appointment_payments_direct_protection check (mode = 'integrated'
        or (protection_paid_cents = 0 and protection_refunded_cents = 0));

-- work: the job's money (the existing movements). protection: Protección charged or returned to the client.
-- warranty / compensation: payouts from the fondo to the client (always 'refunded'); never the professional's money.
alter table public.payment_movements
    add column concept text not null default 'work'
        constraint payment_movements_concept_check check (concept in ('work', 'protection', 'warranty', 'compensation')),
    add constraint payment_movements_concept_kind check (concept = 'work' or kind <> 'delivered'),
    add constraint payment_movements_fund_payout check (concept not in ('warranty', 'compensation') or kind = 'refunded');
-- A change or a cancellation now moves the work and Protección: one movement of each concept at most.
alter table public.payment_movements drop constraint payment_movements_change_id_key,
    add constraint payment_movements_change_concept unique (change_id, concept);
drop index public.payment_movements_one_cancellation;
create unique index payment_movements_one_cancellation on public.payment_movements(appointment_id, concept) where cancellation;

-- Same as 20261123002200 (#22), plus Protección on integrated payment.
create or replace function public.confirm_proposal(p_proposal_id uuid, p_request_id uuid, p_mode text)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    appt public.appointments;
    proposal public.appointment_proposals;
    payment public.appointment_payments;
    total integer;
    protection integer;
begin
    perform public.current_account();
    if p_request_id is null or p_mode is null or p_mode not in ('integrated', 'direct') then
        raise exception using errcode = '22023', message = 'invalid_payment';
    end if;
    select a.* into appt from public.appointments a
      join public.appointment_proposals p on p.appointment_id = a.id
      where p.id = p_proposal_id for update of a;
    if appt.id is null or appt.client_id <> actor then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    perform private.lock_agenda(appt.profile_id);
    select * into payment from public.appointment_payments p where p.client_id = actor and p.request_id = p_request_id;
    if payment.appointment_id is not null then
        if payment.proposal_id <> p_proposal_id or payment.mode <> p_mode then
            raise exception using errcode = '22023', message = 'retry_conflict';
        end if;
        return to_jsonb(payment);
    end if;
    select * into proposal from public.appointment_proposals p where p.id = p_proposal_id;
    if proposal.status = 'accepted' then
        select * into payment from public.appointment_payments p where p.proposal_id = p_proposal_id;
        if payment.appointment_id is not null and payment.mode = p_mode then
            return to_jsonb(payment);
        end if;
        raise exception using errcode = 'PT409', message = 'incompatible_state';
    end if;
    if proposal.status <> 'pending' then
        raise exception using errcode = 'PT409', message = 'stale_version';
    end if;
    if appt.stage <> 'pending' then
        raise exception using errcode = 'PT409', message = 'incompatible_state';
    end if;
    total := greatest(proposal.amount_cents, coalesce(proposal.visit_fee_cents, 0));
    if total = 0 then
        raise exception using errcode = '22023', message = 'payment_not_required';
    end if;
    protection := case when p_mode = 'integrated' then private.protection_cents(total) else 0 end;
    perform private.reserve_proposal(appt, proposal);
    begin
        insert into public.appointment_payments(appointment_id, proposal_id, client_id, professional_id, request_id,
            mode, agreed_cents, paid_cents, pending_cents, protection_paid_cents)
          values (appt.id, proposal.id, actor, appt.professional_id, p_request_id, p_mode, total,
            case when p_mode = 'integrated' then total else 0 end,
            case when p_mode = 'integrated' then total else 0 end, protection)
          returning * into payment;
    exception when unique_violation then
        raise exception using errcode = '22023', message = 'retry_conflict';
    end;
    if p_mode = 'integrated' then
        insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, concept)
          values (appt.id, 'paid', total, actor, 'work'), (appt.id, 'paid', protection, actor, 'protection');
    end if;
    return to_jsonb(payment);
end;
$$;

-- Same as 20261123012610 (agenda open hours), plus Protección following the price.
create or replace function public.accept_change(p_change_id uuid, p_mode text default null)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    appt public.appointments;
    change public.appointment_changes;
    base public.appointment_proposals;
    accepted public.appointment_proposals;
    payment public.appointment_payments;
    total integer;
    diff integer := 0;
    integrated boolean;
    mode text;
    held integer;
    protection_delta integer := 0;
begin
    perform public.current_account();
    select a.* into appt from public.appointments a
      join public.appointment_changes c on c.appointment_id = a.id
      where c.id = p_change_id for update of a;
    select * into change from public.appointment_changes c where c.id = p_change_id;
    if appt.id is null or actor not in (appt.client_id, appt.professional_id) or actor = change.author_id then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    perform private.lock_agenda(appt.profile_id);
    if change.status = 'accepted' then
        return to_jsonb(change);
    end if;
    if change.status <> 'pending' then
        raise exception using errcode = 'PT409', message = 'stale_version';
    end if;
    if change.kind <> 'change' then
        raise exception using errcode = '22023', message = 'invalid_change';
    end if;
    select * into base from public.appointment_proposals p where p.appointment_id = appt.id and p.status = 'accepted';
    if appt.stage not in ('confirmed', 'started') or base.id is distinct from change.base_proposal_id then
        raise exception using errcode = 'PT409', message = 'incompatible_state';
    end if;
    if appt.stage = 'started' and (change.start_at <> base.start_at or change.address is not null) then
        raise exception using errcode = 'PT409', message = 'already_started';
    end if;
    if (change.start_at, change.end_at) <> (base.start_at, base.end_at) then
        if change.start_at <> base.start_at and change.start_at <= now() then
            raise exception using errcode = 'PT409', message = 'proposal_expired';
        end if;
        perform private.check_agenda_slot(appt.profile_id, change.start_at, change.end_at, appt.id);
    end if;
    if change.address is not null and not private.point_covered(appt.profile_id, change.latitude, change.longitude) then
        raise exception using errcode = '22023', message = 'out_of_coverage';
    end if;
    select * into payment from public.appointment_payments p where p.appointment_id = appt.id;
    total := greatest(change.amount_cents, coalesce(change.visit_fee_cents, 0));
    if payment.appointment_id is not null then
        integrated := payment.mode = 'integrated';
        diff := total - payment.agreed_cents;
        if integrated and diff < 0 and -diff > payment.pending_cents then
            -- Money already delivered to the professional cannot be refunded by a change.
            raise exception using errcode = 'PT409', message = 'incompatible_state';
        end if;
    elsif total > 0 then
        -- The appointment had no cost: the client chooses how the new amount is paid.
        mode := coalesce(change.payment_mode, case when actor = appt.client_id then p_mode end);
        if mode is null or mode not in ('integrated', 'direct') then
            raise exception using errcode = '22023', message = 'invalid_payment';
        end if;
        integrated := mode = 'integrated';
    end if;
    -- Protección follows the price: 5 % of an increase up to the maximum held, the proportional part of a reduction,
    -- or the whole rule when the appointment had no cost before.
    if integrated then
        if payment.appointment_id is null then
            protection_delta := private.protection_cents(total);
        else
            held := payment.protection_paid_cents - payment.protection_refunded_cents;
            if diff > 0 then
                protection_delta := least(round(diff * 0.05)::integer, greatest(5000 - held, 0));
            elsif diff < 0 then
                protection_delta := -round(held * (-diff)::numeric / payment.agreed_cents)::integer;
            end if;
        end if;
    end if;
    -- The new conditions become the accepted proposal; the previous one stays in history as replaced.
    update public.appointment_proposals set status = 'replaced' where id = base.id;
    insert into public.appointment_proposals(appointment_id, author_id, version, request_id, scope, start_at, end_at,
        duration_minutes, amount_cents, visit_fee_cents, materials_included, travel_included, status, decided_at)
      values (appt.id, change.author_id,
        (select max(p.version) + 1 from public.appointment_proposals p where p.appointment_id = appt.id),
        change.id, change.scope, change.start_at, change.end_at, change.duration_minutes, change.amount_cents,
        change.visit_fee_cents, change.materials_included, change.travel_included, 'accepted', now())
      returning * into accepted;
    begin
        update public.agenda_reservations set during = tstzrange(change.start_at, change.end_at, '[)'),
            proposal_id = accepted.id
          where appointment_id = appt.id;
    exception when exclusion_violation then
        raise exception using errcode = 'PT409', message = 'slot_unavailable';
    end;
    if change.address is not null then
        update public.appointments set address = change.address, latitude = change.latitude, longitude = change.longitude
          where id = appt.id;
    end if;
    if payment.appointment_id is not null then
        update public.appointment_payments set proposal_id = accepted.id, agreed_cents = total,
            paid_cents = paid_cents + case when integrated then greatest(diff, 0) else 0 end,
            pending_cents = pending_cents + case when integrated then diff else 0 end,
            refunded_cents = refunded_cents + case when integrated then greatest(-diff, 0) else 0 end,
            protection_paid_cents = protection_paid_cents + greatest(protection_delta, 0),
            protection_refunded_cents = protection_refunded_cents + greatest(-protection_delta, 0)
          where appointment_id = appt.id;
    elsif total > 0 then
        diff := total;
        insert into public.appointment_payments(appointment_id, proposal_id, client_id, professional_id, request_id,
            mode, agreed_cents, paid_cents, pending_cents, protection_paid_cents)
          values (appt.id, accepted.id, appt.client_id, appt.professional_id, change.id, mode, total,
            case when integrated then total else 0 end, case when integrated then total else 0 end, protection_delta);
    end if;
    -- Direct payment records the agreement only: no integrated money is invented.
    if integrated and diff <> 0 then
        insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, change_id)
          values (appt.id, case when diff > 0 then 'paid' else 'refunded' end, abs(diff), actor, change.id);
    end if;
    if protection_delta <> 0 then
        insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, change_id, concept)
          values (appt.id, case when protection_delta > 0 then 'paid' else 'refunded' end, abs(protection_delta), actor,
            change.id, 'protection');
    end if;
    update public.appointment_changes set status = 'accepted', decided_at = now(), result_proposal_id = accepted.id,
        payment_mode = coalesce(payment_mode, mode)
      where id = change.id returning * into change;
    update public.appointments set version = version + 1 where id = appt.id;
    insert into public.appointment_events(appointment_id, proposal_id, change_id, kind, actor_id, recipient_id)
      values (appt.id, accepted.id, change.id, 'change_accepted', actor, change.author_id);
    return to_jsonb(change);
end;
$$;

-- Same as 20261123012400 (#24); the cancellation refund of each concept is reported apart.
create or replace function private.appointment_marks(p_id uuid)
returns jsonb language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('id', a.id, 'stage', a.stage, 'version', a.version, 'started_at', a.started_at,
        'cancelled_at', a.cancelled_at, 'cancelled_by', a.cancelled_by,
        'refunded_cents', coalesce((select m.amount_cents from public.payment_movements m
            where m.appointment_id = a.id and m.cancellation and m.concept = 'work'), 0),
        'protection_refunded_cents', coalesce((select m.amount_cents from public.payment_movements m
            where m.appointment_id = a.id and m.cancellation and m.concept = 'protection'), 0))
    from public.appointments a where a.id = p_id
$$;
revoke all on function private.appointment_marks(uuid) from public, anon, authenticated;

-- Same as 20261123012400 (#24), plus the whole Protección returned.
create or replace function public.cancel_appointment(p_appointment_id uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    appt public.appointments;
    payment public.appointment_payments;
begin
    perform public.current_account();
    select * into appt from public.appointments a where a.id = p_appointment_id for update;
    if appt.id is null or actor not in (appt.client_id, appt.professional_id) then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    -- Same lock order as accept_proposal/confirm_proposal/accept_change: appointment row, then agenda.
    perform private.lock_agenda(appt.profile_id);
    if appt.stage = 'cancelled' then
        return private.appointment_marks(appt.id);
    end if;
    if appt.stage = 'started' then
        raise exception using errcode = 'PT409', message = 'already_started';
    end if;
    if appt.stage <> 'confirmed' then
        raise exception using errcode = 'PT409', message = 'incompatible_state';
    end if;
    delete from public.agenda_reservations r where r.appointment_id = appt.id;
    update public.appointment_changes set status = 'superseded', decided_at = now()
      where appointment_id = appt.id and status = 'pending';
    select * into payment from public.appointment_payments p where p.appointment_id = appt.id for update;
    -- Only integrated money still pending is returned; a direct payment was never handled by the app.
    if payment.mode = 'integrated' and payment.pending_cents > 0 then
        insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, cancellation)
          values (appt.id, 'refunded', payment.pending_cents, actor, true);
        update public.appointment_payments set refunded_cents = refunded_cents + pending_cents, pending_cents = 0
          where appointment_id = appt.id;
    end if;
    -- Protección is returned in full: cancelling before the start is never a penalty.
    if payment.mode = 'integrated' and payment.protection_paid_cents > payment.protection_refunded_cents then
        insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, cancellation, concept)
          values (appt.id, 'refunded', payment.protection_paid_cents - payment.protection_refunded_cents, actor, true,
            'protection');
        update public.appointment_payments set protection_refunded_cents = protection_paid_cents
          where appointment_id = appt.id;
    end if;
    update public.appointments set stage = 'cancelled', cancelled_at = now(), cancelled_by = actor,
        version = version + 1 where id = appt.id;
    insert into public.appointment_events(appointment_id, kind, actor_id, recipient_id)
      values (appt.id, 'cancelled', actor, case when actor = appt.client_id then appt.professional_id else appt.client_id end);
    return private.appointment_marks(appt.id);
end;
$$;
