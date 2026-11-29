-- Compensation when the professional does not show up (#91, ADR 0003).
-- When the administrator decides «no realizada» on an appointment with integrated payment, the whole Protección
-- still held is returned and the fondo de Protección pays the client a 1000-cent compensation, once per appointment.
-- The work money is not touched here: it is still settled by the incident's own settlement (#31).

create unique index payment_movements_one_compensation on public.payment_movements(appointment_id)
    where concept = 'compensation';

create function private.compensate_absence(p_appointment_id uuid, p_actor uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare payment public.appointment_payments;
begin
    select * into payment from public.appointment_payments p where p.appointment_id = p_appointment_id for update;
    if payment.mode is distinct from 'integrated' or exists (select 1 from public.payment_movements m
        where m.appointment_id = p_appointment_id and m.concept = 'compensation') then
        return;
    end if;
    if payment.protection_paid_cents > payment.protection_refunded_cents then
        insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, concept)
          values (p_appointment_id, 'refunded', payment.protection_paid_cents - payment.protection_refunded_cents,
            p_actor, 'protection');
        update public.appointment_payments set protection_refunded_cents = protection_paid_cents
          where appointment_id = p_appointment_id;
    end if;
    insert into public.payment_movements(appointment_id, kind, amount_cents, actor_id, concept)
      values (p_appointment_id, 'refunded', 1000, p_actor, 'compensation');
end;
$$;
revoke all on function private.compensate_absence(uuid, uuid) from public, anon, authenticated;

-- Same as 20261123013100 (#31), plus the compensation of an absence.
create or replace function public.admin_decide_incident_performance(p_incident_id uuid, p_decision text, p_reason text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    locked record;
    v_reason text := btrim(p_reason);
begin
    select * into locked from private.lock_incident_for_decision(p_incident_id, p_reason);
    if p_decision is null or p_decision not in ('performed', 'not_performed', 'missing_evidence') then
        raise exception using errcode = '22023', message = 'invalid_decision';
    end if;
    if (locked.incident).performance_decision is not null then
        if (locked.incident).performance_decision = p_decision and (locked.incident).performance_decided_by = locked.actor
           and (locked.incident).performance_reason = v_reason then
            return to_jsonb(locked.incident);
        end if;
        raise exception using errcode = 'PT409', message = 'decision_already_recorded';
    end if;
    if (locked.incident).status <> 'open' then
        raise exception using errcode = 'PT409', message = 'incident_closed';
    end if;
    update public.incidents set performance_decision = p_decision, performance_reason = v_reason,
        performance_decided_by = locked.actor, performance_decided_at = clock_timestamp()
      where id = (locked.incident).id;
    if p_decision = 'not_performed' then
        perform private.compensate_absence((locked.appt).id, locked.actor);
    end if;
    return private.after_incident_decision((locked.incident).id, locked.actor);
end;
$$;
