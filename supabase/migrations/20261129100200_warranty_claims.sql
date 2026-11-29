-- Warranty claims and the fondo de Protección (#91, ADR 0003, GLOSSARY «Reclamación de garantía»).
-- A warranty claim is not an incident: incidents stay reserved to before the delivery. Only the client of an
-- appointment with integrated payment, closed ('completed') at most 30 days ago, opens one, with a description and
-- concrete chat messages as evidence (copied, like incident evidence). At most one open claim per appointment.
-- Administration resolves it once with an amount between 0 and the work paid and not refunded (minus earlier warranty
-- payouts of the same appointment) and a mandatory reason. The amount is paid by the fondo de Protección, even into the
-- red, as a 'warranty' payment movement: it never touches what was delivered to the professional, the reviews or the
-- appointment. Client and professional get a 'warranty_resolved' notice carrying the amount and the reason (also in
-- its push, story 11). The resolution is never edited.
-- The fondo is derived, not an account: Protección charged − Protección returned − warranty payouts − compensations.

create table public.warranty_claims (
    id uuid primary key default gen_random_uuid(),
    appointment_id uuid not null references public.appointments(id),
    client_id uuid not null references auth.users(id),
    professional_id uuid not null references auth.users(id),
    request_id uuid not null,
    description text not null check (length(description) between 1 and 2000),
    status text not null default 'open' constraint warranty_claims_status_check check (status in ('open', 'resolved')),
    amount_cents integer check (amount_cents >= 0),
    reason text check (length(reason) between 1 and 2000),
    resolved_by uuid references auth.users(id),
    resolved_at timestamptz,
    created_at timestamptz not null default clock_timestamp(),
    unique (client_id, request_id),
    constraint warranty_claims_resolution check ((status = 'resolved') = (amount_cents is not null)
        and (status = 'resolved') = (reason is not null) and (status = 'resolved') = (resolved_by is not null)
        and (status = 'resolved') = (resolved_at is not null))
);
create unique index warranty_claims_one_open on public.warranty_claims(appointment_id) where status = 'open';
alter table public.warranty_claims enable row level security;
revoke all on public.warranty_claims from public, anon, authenticated;
grant select on public.warranty_claims to authenticated;

create table public.warranty_claim_evidence (
    id uuid primary key default gen_random_uuid(),
    claim_id uuid not null references public.warranty_claims(id),
    message_id uuid not null references public.chat_messages(id),
    message_author_id uuid not null references auth.users(id),
    message_body text,
    message_created_at timestamptz not null,
    attachment_kind text,
    attachment_path text,
    attachment_type text,
    created_at timestamptz not null default clock_timestamp(),
    unique (claim_id, message_id)
);
alter table public.warranty_claim_evidence enable row level security;
revoke all on public.warranty_claim_evidence from public, anon, authenticated;
grant select on public.warranty_claim_evidence to authenticated;

-- Both participants of the appointment, or an administrator.
create function public.can_read_warranty_claim(p_claim_id uuid)
returns boolean language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.warranty_claims c where c.id = p_claim_id
        and (auth.uid() in (c.client_id, c.professional_id)
             or exists (select 1 from private.administrators ad where ad.user_id = auth.uid())));
$$;
revoke all on function public.can_read_warranty_claim(uuid) from public, anon;
grant execute on function public.can_read_warranty_claim(uuid) to authenticated;
create policy participants_and_review_read on public.warranty_claims for select to authenticated
    using (public.can_read_warranty_claim(id));
create policy participants_and_review_read on public.warranty_claim_evidence for select to authenticated
    using (public.can_read_warranty_claim(claim_id));

-- A chat file contributed to a claim becomes readable to the review, and nothing else of the conversation.
create function public.can_read_warranty_evidence(p_path text)
returns boolean language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.warranty_claim_evidence e
        where e.attachment_path = p_path and public.can_read_warranty_claim(e.claim_id));
$$;
revoke all on function public.can_read_warranty_evidence(text) from public, anon;
grant execute on function public.can_read_warranty_evidence(text) to authenticated;
create policy warranty_evidence_read on storage.objects for select to authenticated
    using (bucket_id = 'chat-attachments' and public.can_read_warranty_evidence(name));

create function private.keep_warranty_claim()
returns trigger language plpgsql set search_path = '' as $$
begin
    if tg_op = 'DELETE' or (new.id, new.appointment_id, new.client_id, new.professional_id, new.request_id,
        new.description, new.created_at) is distinct from (old.id, old.appointment_id, old.client_id,
        old.professional_id, old.request_id, old.description, old.created_at)
       or (old.status = 'resolved' and (new.status, new.amount_cents, new.reason, new.resolved_by, new.resolved_at)
           is distinct from (old.status, old.amount_cents, old.reason, old.resolved_by, old.resolved_at)) then
        raise exception using errcode = '42501', message = 'warranty_resolution_locked';
    end if;
    return new;
end;
$$;
revoke all on function private.keep_warranty_claim() from public, anon, authenticated;
create trigger warranty_claims_keep before update or delete on public.warranty_claims
    for each row execute function private.keep_warranty_claim();
create trigger warranty_claim_evidence_append_only before update or delete on public.warranty_claim_evidence
    for each row execute function private.keep_evidence();

-- The payout of a claim is one 'warranty' movement.
alter table public.payment_movements add column warranty_claim_id uuid unique references public.warranty_claims(id),
    add constraint payment_movements_warranty_claim check ((concept = 'warranty') = (warranty_claim_id is not null));

do $$
declare
    definition text := (select pg_get_constraintdef(c.oid) from pg_constraint c
        where c.conrelid = 'public.appointment_events'::regclass and c.conname = 'appointment_events_kind_check');
begin
    if definition not like '%ARRAY[%' then
        raise exception 'unexpected appointment_events_kind_check: %', definition;
    end if;
    if definition not like '%''warranty_resolved''%' then
        execute 'alter table public.appointment_events drop constraint appointment_events_kind_check, add constraint '
            || 'appointment_events_kind_check ' || replace(definition, 'ARRAY[', 'ARRAY[''warranty_resolved''::text, ');
    end if;
end;
$$;

create function private.warranty_claim_json(p_claim_id uuid)
returns jsonb language sql stable security definer set search_path = '' as $$
    select to_jsonb(c) || jsonb_build_object('warranty_claim_evidence', coalesce((select jsonb_agg(to_jsonb(e) order by e.message_created_at)
        from public.warranty_claim_evidence e where e.claim_id = c.id), '[]'::jsonb))
    from public.warranty_claims c where c.id = p_claim_id
$$;
revoke all on function private.warranty_claim_json(uuid) from public, anon, authenticated;

-- What the fondo can still pay back for one appointment: the work paid and not refunded, minus earlier payouts.
create function private.warranty_limit(p_appointment_id uuid)
returns integer language sql stable security definer set search_path = '' as $$
    select greatest(p.paid_cents - p.refunded_cents - coalesce((select sum(m.amount_cents) from public.payment_movements m
        where m.appointment_id = p.appointment_id and m.concept = 'warranty'), 0)::integer, 0)
    from public.appointment_payments p where p.appointment_id = p_appointment_id
$$;
revoke all on function private.warranty_limit(uuid) from public, anon, authenticated;

-- Returns the claim row plus 'warranty_claim_evidence' (same shape as the table embed).
-- p_message_ids: messages of the appointment's conversation shown to administration as evidence (may be empty).
-- Reuse p_request_id after an uncertain answer: the first result is returned, never a second claim.
create function public.open_warranty_claim(p_appointment_id uuid, p_request_id uuid, p_description text,
    p_message_ids uuid[], p_visibility_acknowledged boolean)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    appt public.appointments;
    payment public.appointment_payments;
    result public.warranty_claims;
begin
    perform public.current_account();
    select * into appt from public.appointments a where a.id = p_appointment_id for update;
    if appt.id is null or appt.client_id <> actor then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    if p_visibility_acknowledged is distinct from true then
        raise exception using errcode = '22023', message = 'visibility_not_acknowledged';
    end if;
    if p_request_id is null or p_description is null or length(btrim(p_description)) not between 1 and 2000 then
        raise exception using errcode = '22023', message = 'invalid_claim';
    end if;
    if exists (select 1 from unnest(coalesce(p_message_ids, '{}')) x(id)
        where not exists (select 1 from public.chat_messages m where m.id = x.id and m.conversation_id = appt.conversation_id)) then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    select * into result from public.warranty_claims c where c.client_id = actor and c.request_id = p_request_id;
    if result.id is not null then
        if result.appointment_id <> appt.id then
            raise exception using errcode = '22023', message = 'retry_conflict';
        end if;
        return private.warranty_claim_json(result.id);
    end if;
    select * into payment from public.appointment_payments p where p.appointment_id = appt.id;
    if payment.mode is distinct from 'integrated' then
        raise exception using errcode = 'PT409', message = 'not_integrated';
    end if;
    if appt.stage <> 'completed' then
        raise exception using errcode = 'PT409', message = 'incompatible_state';
    end if;
    if appt.completed_at < now() - interval '30 days' then
        raise exception using errcode = 'PT409', message = 'warranty_expired';
    end if;
    if exists (select 1 from public.warranty_claims c where c.appointment_id = appt.id and c.status = 'open') then
        raise exception using errcode = 'PT409', message = 'claim_open';
    end if;
    insert into public.warranty_claims(appointment_id, client_id, professional_id, request_id, description)
      values (appt.id, actor, appt.professional_id, p_request_id, btrim(p_description))
      returning * into result;
    insert into public.warranty_claim_evidence(claim_id, message_id, message_author_id, message_body, message_created_at,
        attachment_kind, attachment_path, attachment_type)
    select result.id, m.id, m.author_id, m.body, m.created_at, m.attachment_kind, m.attachment_path, m.attachment_type
      from public.chat_messages m where m.id = any(coalesce(p_message_ids, '{}'))
    on conflict do nothing;
    return private.warranty_claim_json(result.id);
end;
$$;
revoke all on function public.open_warranty_claim(uuid, uuid, text, uuid[], boolean) from public, anon;
grant execute on function public.open_warranty_claim(uuid, uuid, text, uuid[], boolean) to authenticated;

-- The review of one claim: the claim, its evidence, the accepted conditions and the money; never the place or chat.
create function private.warranty_review(p_claim_id uuid)
returns jsonb language sql stable security definer set search_path = '' as $$
    select private.warranty_claim_json(c.id) - 'client_id' - 'professional_id' - 'resolved_by' - 'warranty_claim_evidence'
        || jsonb_build_object(
        'resolved_by_email', (select u.email from auth.users u where u.id = c.resolved_by),
        'appointment', jsonb_build_object('id', a.id, 'stage', a.stage, 'problem', a.problem,
            'profile_name', (select ap.name from public.approved_profiles ap where ap.profile_id = a.profile_id),
            'started_at', a.started_at, 'done_at', a.done_at, 'completed_at', a.completed_at),
        'conditions', (select jsonb_build_object('scope', pr.scope, 'start_at', pr.start_at, 'end_at', pr.end_at,
            'amount_cents', pr.amount_cents, 'visit_fee_cents', pr.visit_fee_cents)
            from public.appointment_proposals pr where pr.appointment_id = a.id and pr.status = 'accepted'),
        'payment', jsonb_build_object('agreed_cents', p.agreed_cents, 'work_cents', p.paid_cents - p.refunded_cents,
            'delivered_cents', p.delivered_cents, 'protection_cents', p.protection_paid_cents - p.protection_refunded_cents,
            'max_amount_cents', case when c.status = 'open' then private.warranty_limit(a.id) else c.amount_cents end),
        'evidence', coalesce((select jsonb_agg(jsonb_build_object('id', e.id, 'message_body', e.message_body,
            'message_author_role', case when e.message_author_id = a.client_id then 'client' else 'professional' end,
            'message_created_at', e.message_created_at, 'attachment_kind', e.attachment_kind,
            'attachment_path', e.attachment_path, 'attachment_type', e.attachment_type) order by e.message_created_at)
            from public.warranty_claim_evidence e where e.claim_id = c.id), '[]'::jsonb))
    from public.warranty_claims c
    join public.appointments a on a.id = c.appointment_id
    join public.appointment_payments p on p.appointment_id = a.id
    where c.id = p_claim_id
$$;
revoke all on function private.warranty_review(uuid) from public, anon, authenticated;

-- Panel list, like admin_incidents: 'open' (default), 'resolved' or 'all'; own appointments omitted.
create function public.admin_warranty_claims(p_status text default 'open')
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare actor uuid := private.require_administrator();
begin
    if p_status is null or p_status not in ('open', 'resolved', 'all') then
        raise exception using errcode = '22023', message = 'invalid_status';
    end if;
    return coalesce((select jsonb_agg(private.warranty_review(x.id) order by x.created_at desc) from (
        select c.id, c.created_at from public.warranty_claims c
        where (p_status = 'all' or c.status = p_status) and actor not in (c.client_id, c.professional_id)
        order by c.created_at desc limit 200) x), '[]'::jsonb);
end;
$$;

-- Resolves an open claim once. Repeating the same resolution returns it; any other is refused.
create function public.admin_resolve_warranty_claim(p_claim_id uuid, p_amount_cents integer, p_reason text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := private.require_administrator();
    v_reason text := btrim(p_reason);
    claim public.warranty_claims;
    appt public.appointments;
    events uuid[];
begin
    if v_reason is null or length(v_reason) not between 1 and 2000 then
        raise exception using errcode = '22023', message = 'reason_required';
    end if;
    select * into claim from public.warranty_claims c where c.id = p_claim_id;
    if claim.id is null then
        raise exception using errcode = '22023', message = 'claim_not_found';
    end if;
    -- Same lock order as every writer of the appointment: appointment row, then payment.
    select * into appt from public.appointments a where a.id = claim.appointment_id for update;
    if actor in (appt.client_id, appt.professional_id) then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    perform 1 from public.appointment_payments p where p.appointment_id = appt.id for update;
    select * into claim from public.warranty_claims c where c.id = p_claim_id;
    if claim.status = 'resolved' then
        if claim.amount_cents = p_amount_cents and claim.reason = v_reason and claim.resolved_by = actor then
            return private.warranty_review(claim.id);
        end if;
        raise exception using errcode = 'PT409', message = 'decision_already_recorded';
    end if;
    if p_amount_cents is null or p_amount_cents < 0 or p_amount_cents > private.warranty_limit(appt.id) then
        raise exception using errcode = '22023', message = 'invalid_amount';
    end if;
    update public.warranty_claims set status = 'resolved', amount_cents = p_amount_cents, reason = v_reason,
        resolved_by = actor, resolved_at = clock_timestamp()
      where id = claim.id;
    if p_amount_cents > 0 then
        insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, concept, warranty_claim_id)
          values (appt.id, 'refunded', p_amount_cents, actor, 'warranty', claim.id);
    end if;
    with added as (
        insert into public.appointment_events(appointment_id, kind, actor_id, recipient_id)
          values (appt.id, 'warranty_resolved', actor, appt.client_id),
                 (appt.id, 'warranty_resolved', actor, appt.professional_id)
        returning id
    ) select array_agg(id) into events from added;
    -- Story 11: the notice (and its push) says how much and why. The notices exist once the insert has finished.
    update private.notices n set payload = n.payload || jsonb_build_object('amount_cents', p_amount_cents, 'reason', v_reason)
     where n.kind = 'appointment' and n.source_id = any(events);
    return private.warranty_review(claim.id);
end;
$$;

-- The fondo de Protección now, in cents. Shared with the Cuadro de ingresos (#93).
create function private.protection_fund()
returns jsonb language sql stable security definer set search_path = '' as $$
    select jsonb_build_object('charged_cents', x.charged, 'refunded_cents', x.refunded, 'warranty_cents', x.warranty,
        'compensation_cents', x.compensation, 'balance_cents', x.charged - x.refunded - x.warranty - x.compensation)
    from (select
        coalesce(sum(m.amount_cents) filter (where m.concept = 'protection' and m.kind = 'paid'), 0)::integer as charged,
        coalesce(sum(m.amount_cents) filter (where m.concept = 'protection' and m.kind = 'refunded'), 0)::integer as refunded,
        coalesce(sum(m.amount_cents) filter (where m.concept = 'warranty'), 0)::integer as warranty,
        coalesce(sum(m.amount_cents) filter (where m.concept = 'compensation'), 0)::integer as compensation
        from public.payment_movements m) x
$$;
revoke all on function private.protection_fund() from public, anon, authenticated;

create function public.admin_protection_fund()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
    perform private.require_administrator();
    return private.protection_fund();
end;
$$;

revoke all on function public.admin_warranty_claims(text), public.admin_resolve_warranty_claim(uuid, integer, text),
    public.admin_protection_fund() from public, anon;
grant execute on function public.admin_warranty_claims(text), public.admin_resolve_warranty_claim(uuid, integer, text),
    public.admin_protection_fund() to authenticated;

-- The push of a resolved warranty claim carries its amount and reason (story 11), so the notification can say them;
-- every other push still carries identifiers and kinds only.
create or replace function public.claim_push_deliveries(p_limit integer default 50)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare picked uuid[];
begin
    update private.push_deliveries set status = 'expired'
     where status in ('pending', 'sending') and created_at < now() - interval '1 day';
    update private.push_deliveries x set status = 'dropped'
     where x.status in ('pending', 'sending') and not exists (
           select 1 from private.push_devices d where d.installation_id = x.installation_id
              and d.user_id = x.recipient_id and d.enabled and d.invalid_at is null);
    select array_agg(id) into picked from (
        select x.id from private.push_deliveries x
         where x.status in ('pending', 'sending') and x.next_attempt_at <= now()
         order by x.next_attempt_at, x.created_at limit greatest(1, least(coalesce(p_limit, 50), 500))
         for update skip locked) due;
    update private.push_deliveries set status = 'sending', attempts = attempts + 1,
        next_attempt_at = now() + interval '2 minutes' where id = any(picked);
    return coalesce((select jsonb_agg(jsonb_build_object(
            'delivery_id', x.id, 'token', d.token, 'recipient_id', x.recipient_id, 'notice_id', n.id,
            'kind', n.kind, 'event', coalesce(n.payload->>'event', n.payload->>'status'),
            'conversation_id', n.payload->>'conversation_id', 'appointment_id', n.payload->>'appointment_id',
            'created_at', n.created_at)
            || case when n.kind = 'appointment' and n.payload->>'event' = 'warranty_resolved'
                    then jsonb_build_object('amount_cents', (n.payload->>'amount_cents')::integer, 'reason', n.payload->>'reason')
                    else '{}'::jsonb end
            order by x.next_attempt_at)
        from private.push_deliveries x
        join private.push_devices d on d.installation_id = x.installation_id
        join private.notices n on n.id = x.notice_id
        where x.id = any(picked)), '[]'::jsonb);
end;
$$;
revoke all on function public.claim_push_deliveries(integer) from public, anon, authenticated;
grant execute on function public.claim_push_deliveries(integer) to service_role;
