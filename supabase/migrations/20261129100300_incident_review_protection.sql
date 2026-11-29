-- The incident review (#31) tells Protección, compensation and warranty movements apart from the work (#91).
-- Same as 20261123013100 otherwise.
create or replace function private.incident_review(p_incident_id uuid)
returns jsonb language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object(
        'id', i.id, 'kind', i.kind, 'description', i.description, 'performance', i.performance, 'status', i.status,
        'created_at', i.created_at, 'resolved_at', i.resolved_at,
        'opened_by_role', case when i.opened_by = a.client_id then 'client' else 'professional' end,
        'opening', jsonb_build_object('appointment_stage', i.appointment_stage, 'payment_mode', i.payment_mode,
            'pending_cents', i.pending_cents, 'delivered_cents', i.delivered_cents, 'blocks_delivery', i.blocks_delivery),
        'can_settle', private.incident_settleable(i, a, p),
        'settlement', i.settlement, 'settlement_refunded_cents', i.settlement_refunded_cents,
        'settlement_delivered_cents', i.settlement_delivered_cents, 'settlement_reason', i.settlement_reason,
        'settled_at', i.settled_at, 'settled_by_email', (select u.email from auth.users u where u.id = i.settled_by),
        'performance_decision', i.performance_decision, 'performance_reason', i.performance_reason,
        'performance_decided_at', i.performance_decided_at,
        'performance_decided_by_email', (select u.email from auth.users u where u.id = i.performance_decided_by),
        'appointment', jsonb_build_object('id', a.id, 'stage', a.stage, 'problem', a.problem,
            'profile_name', (select ap.name from public.approved_profiles ap where ap.profile_id = a.profile_id),
            'requested_start', a.requested_start, 'requested_end', a.requested_end, 'started_at', a.started_at,
            'done_at', a.done_at, 'close_due_at', a.close_due_at, 'completed_at', a.completed_at,
            'completion', a.completion),
        'conditions', (select jsonb_build_object('version', c.version, 'scope', c.scope, 'start_at', c.start_at,
            'end_at', c.end_at, 'duration_minutes', c.duration_minutes, 'amount_cents', c.amount_cents,
            'visit_fee_cents', c.visit_fee_cents, 'materials_included', c.materials_included,
            'travel_included', c.travel_included)
            from public.appointment_proposals c where c.appointment_id = a.id and c.status = 'accepted'),
        'payment', case when p.appointment_id is null then null else jsonb_build_object('mode', p.mode,
            'agreed_cents', p.agreed_cents, 'paid_cents', p.paid_cents, 'pending_cents', p.pending_cents,
            'refunded_cents', p.refunded_cents, 'delivered_cents', p.delivered_cents,
            'protection_paid_cents', p.protection_paid_cents, 'protection_refunded_cents', p.protection_refunded_cents) end,
        'movements', coalesce((select jsonb_agg(jsonb_build_object('kind', m.kind, 'concept', m.concept, 'amount_cents', m.amount_cents,
            'created_at', m.created_at, 'by', case when m.actor_id is null then 'system'
                when m.actor_id = a.client_id then 'client' when m.actor_id = a.professional_id then 'professional'
                else 'administration' end) order by m.created_at, m.concept desc, m.kind)
            from public.payment_movements m where m.appointment_id = a.id), '[]'::jsonb),
        'evidence', coalesce((select jsonb_agg(jsonb_build_object('id', e.id, 'kind', e.kind, 'note', e.note,
            'author_role', case when e.author_id = a.client_id then 'client' else 'professional' end,
            'message_author_role', case when e.message_author_id is null then null
                when e.message_author_id = a.client_id then 'client' else 'professional' end,
            'message_body', e.message_body, 'message_created_at', e.message_created_at,
            'attachment_kind', e.attachment_kind, 'attachment_path', e.attachment_path,
            'attachment_type', e.attachment_type, 'created_at', e.created_at) order by e.created_at)
            from public.incident_evidence e where e.incident_id = i.id), '[]'::jsonb))
    from public.incidents i
    join public.appointments a on a.id = i.appointment_id
    left join public.appointment_payments p on p.appointment_id = a.id
    where i.id = p_incident_id
$$;
