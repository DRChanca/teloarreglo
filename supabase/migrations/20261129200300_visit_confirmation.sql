-- Confirmación de visita (#92, spec #90): «¿Estarás en casa?» for the client of a Pro Asistente professional, on the
-- same clock as the call notice (#77, private.run_call_notices, every minute).
--   * Due: confirmed, current start (agenda reservation) within the next 120 minutes, and the professional on
--     Pro Asistente when it is due. One confirmed with less margin is asked on the next run. Kind
--     'visit_confirmation' for the client; payload: identifiers and the start it asks about, nothing personal.
--   * public.visit_confirmations keeps the question for the current start and the client's answer ('yes', 'late',
--     'reschedule'). Participants read it (the professional sees it in the appointment, embedded from appointments).
--   * Each question belongs to one start. After a change of time (the reservation moves) the old answer is no longer
--     visible or answerable, and the next run inside the two hours asks again for the new start, replacing the old
--     question and its answer. A cancellation leaves nothing to answer.
--   * Call notice: when the answer for the current start is 'yes' and was given at least one hour before it, the
--     professional gets 'client_confirmed' («El cliente confirmó») instead of 'call_client'. Otherwise, or without a
--     confirmation (Gratis and Pro), the call notice is unchanged. The plan is checked again at that moment and when
--     the client answers: after leaving Pro Asistente a pending question cannot be answered and an earlier «Sí» no
--     longer replaces the call notice (story 29).
--   * 'reschedule' only records the answer: the app opens the existing change flow (#23).

create table public.visit_confirmations (
    appointment_id uuid primary key references public.appointments(id),
    starts_at timestamptz not null,
    asked_at timestamptz not null default now(),
    answer text check (answer in ('yes', 'late', 'reschedule')),
    answered_at timestamptz,
    check ((answer is null) = (answered_at is null))
);
alter table public.visit_confirmations enable row level security;
revoke all on public.visit_confirmations from public, anon, authenticated;
grant select on public.visit_confirmations to authenticated;
-- Only the question about the current start is visible: after a change of time the old answer no longer shows.
create policy participants_read on public.visit_confirmations for select to authenticated using (
    exists (select 1 from public.appointments a join public.agenda_reservations r on r.appointment_id = a.id
      where a.id = appointment_id and lower(r.during) = starts_at
        and auth.uid() in (a.client_id, a.professional_id))
);

create function public.answer_visit_confirmation(p_appointment_id uuid, p_answer text)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare appt public.appointments; current_start timestamptz; result public.visit_confirmations;
begin
    perform public.current_account();
    select * into appt from public.appointments a where a.id = p_appointment_id;
    if appt.id is null or appt.client_id is distinct from auth.uid() then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    if p_answer is null or p_answer not in ('yes', 'late', 'reschedule') then
        raise exception using errcode = '22023', message = 'invalid_choice';
    end if;
    select lower(r.during) into current_start from public.agenda_reservations r where r.appointment_id = appt.id;
    update public.visit_confirmations v set answer = p_answer, answered_at = now()
     where v.appointment_id = appt.id and appt.stage = 'confirmed' and v.starts_at = current_start and current_start > now()
       and private.plan_at_least(appt.profile_id, 'assistant')
    returning * into result;
    if result.appointment_id is null then
        raise exception using errcode = 'PT409', message = 'visit_confirmation_unavailable';
    end if;
    return to_jsonb(result);
end;
$$;
revoke all on function public.answer_visit_confirmation(uuid, text) from public, anon;
grant execute on function public.answer_visit_confirmation(uuid, text) to authenticated;

create or replace function private.run_call_notices(p_limit integer default 200)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare created integer;
begin
    -- 1. Confirmación de visita, two hours before.
    with due as (
        select a.id, a.client_id, a.conversation_id, lower(r.during) as starts_at from public.appointments a
          join public.agenda_reservations r on r.appointment_id = a.id
         where a.stage = 'confirmed' and lower(r.during) > now() and lower(r.during) <= now() + interval '120 minutes'
           and private.plan_at_least(a.profile_id, 'assistant')
           and not exists (select 1 from public.visit_confirmations v where v.appointment_id = a.id
                              and v.starts_at = lower(r.during))
         order by lower(r.during) limit greatest(1, coalesce(p_limit, 200))
    ), cleared as (
        delete from private.notices n using due
         where n.kind = 'visit_confirmation' and n.source_id = due.id
        returning 1
    ), saved as (
        insert into public.visit_confirmations(appointment_id, starts_at, asked_at)
        select due.id, due.starts_at, now() from due
        on conflict (appointment_id) do update set starts_at = excluded.starts_at, asked_at = excluded.asked_at,
            answer = null, answered_at = null
        returning appointment_id
    )
    select count(*) into created from saved;
    insert into private.notices(recipient_id, kind, source_id, payload)
    select a.client_id, 'visit_confirmation', a.id,
           jsonb_build_object('appointment_id', a.id, 'conversation_id', a.conversation_id, 'starts_at', v.starts_at)
      from public.visit_confirmations v join public.appointments a on a.id = v.appointment_id
     where v.asked_at = now() and v.answer is null
       and not exists (select 1 from private.notices n where n.kind = 'visit_confirmation' and n.source_id = a.id)
    on conflict do nothing;

    -- 2. Call notice one hour before (#77), replaced by «El cliente confirmó» after a «Sí» in time. A new start
    -- replaces a stale call notice (its deliveries cascade).
    delete from private.notices n
     using public.appointments a join public.agenda_reservations r on r.appointment_id = a.id
     where n.kind in ('call_client', 'client_confirmed') and n.source_id = a.id and n.recipient_id = a.professional_id
       and a.stage = 'confirmed' and lower(r.during) > now() and lower(r.during) <= now() + interval '60 minutes'
       and (n.payload->>'starts_at')::timestamptz is distinct from lower(r.during);

    with due as (
        select a.id, a.professional_id, a.conversation_id, lower(r.during) as starts_at,
               exists (select 1 from public.visit_confirmations v where v.appointment_id = a.id
                          and v.starts_at = lower(r.during) and v.answer = 'yes'
                          and v.answered_at <= lower(r.during) - interval '1 hour')
               and private.plan_at_least(a.profile_id, 'assistant') as confirmed_by_client
          from public.appointments a
          join public.agenda_reservations r on r.appointment_id = a.id
         where a.stage = 'confirmed' and lower(r.during) > now() and lower(r.during) <= now() + interval '60 minutes'
           and not exists (select 1 from private.notices n where n.kind in ('call_client', 'client_confirmed')
                              and n.source_id = a.id and n.recipient_id = a.professional_id)
         order by lower(r.during) limit greatest(1, coalesce(p_limit, 200))
    ), added as (
        insert into private.notices(recipient_id, kind, source_id, payload)
        select due.professional_id, case when due.confirmed_by_client then 'client_confirmed' else 'call_client' end, due.id,
               jsonb_build_object('appointment_id', due.id, 'conversation_id', due.conversation_id,
                                  'starts_at', due.starts_at)
          from due
        on conflict do nothing
        returning 1
    )
    select count(*)::integer into created from added;
    return jsonb_build_object('created', created);
end;
$$;
revoke all on function private.run_call_notices(integer) from public, anon, authenticated;
grant execute on function private.run_call_notices(integer) to service_role;
