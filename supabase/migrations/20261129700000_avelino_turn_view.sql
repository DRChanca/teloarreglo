-- Vista guardada de cada turno de Avelino (#110): al volver a entrar a una Consulta, la app necesita lo que antes solo
-- llegaba en la respuesta en vivo de la Edge Function.
--   * safety: recuadro de seguridad del turno (null sin él).
--   * trade: oficio del diagnóstico para «Abrir la Búsqueda» (derivada, sin_resultados).
--   * problem_type: tipo de problema de las tarjetas (catálogo private.problem_types()), para la línea de experiencia.
--   * relaxed_min_rating: la búsqueda relajó la valoración mínima.
-- save_avelino_turn takes them as four optional trailing parameters (the old 12-argument call keeps working);
-- avelino_consultation() returns them in every turn. Older turns read as null/false.

alter table private.avelino_turns
    add column safety text check (length(safety) <= 1000),
    add column trade text check (length(trade) <= 100),
    add column problem_type text check (problem_type is null or problem_type = any(private.problem_types())),
    add column relaxed_min_rating boolean not null default false;

drop function public.save_avelino_turn(uuid, integer, text, text[], text, text, jsonb, jsonb, jsonb, boolean, jsonb, jsonb);

-- Same body as 20261129600000_avelino_consultation.sql plus the four view fields.
create function public.save_avelino_turn(
    p_consultation_id uuid, p_seq integer, p_client_text text, p_photo_paths text[], p_reply text, p_phase text,
    p_recommendations jsonb, p_request jsonb, p_api_messages jsonb, p_simulated boolean, p_usage jsonb, p_state jsonb,
    p_safety text default null, p_trade text default null, p_problem_type text default null,
    p_relaxed_min_rating boolean default false)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare consultation private.avelino_consultations; next_seq integer; saved private.avelino_turns;
begin
    select * into consultation from private.avelino_consultations c where c.id = p_consultation_id for update;
    if consultation.id is null then
        raise exception using errcode = '22023', message = 'avelino_consultation_required';
    elsif consultation.closed_at is not null then
        raise exception using errcode = '22023', message = 'avelino_consultation_closed';
    end if;
    select coalesce(max(t.seq), 0) + 1 into next_seq from private.avelino_turns t where t.consultation_id = p_consultation_id;
    if p_seq is distinct from next_seq then
        raise exception using errcode = 'PT409', message = 'avelino_busy';
    end if;
    begin
        insert into private.avelino_turns(consultation_id, seq, client_text, photo_paths, reply, phase,
                recommendations, request, api_messages, simulated, usage, state, safety, trade, problem_type,
                relaxed_min_rating)
            values (p_consultation_id, p_seq, p_client_text, coalesce(p_photo_paths, '{}'), p_reply, p_phase,
                p_recommendations, p_request, p_api_messages, p_simulated, p_usage, p_state, p_safety, p_trade,
                p_problem_type, coalesce(p_relaxed_min_rating, false))
            returning * into saved;
    exception
        when unique_violation then raise exception using errcode = 'PT409', message = 'avelino_busy';
        when check_violation or not_null_violation then
            raise exception using errcode = '22023', message = 'invalid_turn';
    end;
    return jsonb_build_object('consultation_id', saved.consultation_id, 'seq', saved.seq, 'created_at', saved.created_at);
end;
$$;

-- Same as before plus the four view fields in every turn.
create or replace function public.avelino_consultation()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare consultation private.avelino_consultations;
begin
    perform public.current_account();
    select * into consultation from private.avelino_consultations c where c.client_id = auth.uid() and c.closed_at is null;
    if consultation.id is null then return null; end if;
    return jsonb_build_object('id', consultation.id, 'created_at', consultation.created_at,
        'messages_remaining', greatest(private.avelino_consultation_limit()
            - private.avelino_messages_used(consultation.id), 0),
        'photos_remaining', private.avelino_photo_limit() - private.avelino_photos_used(consultation.id),
        'turns', coalesce((select jsonb_agg(jsonb_build_object('seq', t.seq, 'client_text', t.client_text,
                    'photo_paths', to_jsonb(t.photo_paths), 'reply', t.reply, 'phase', t.phase,
                    'recommendations', t.recommendations, 'request', t.request, 'simulated', t.simulated,
                    'safety', t.safety, 'trade', t.trade, 'problem_type', t.problem_type,
                    'relaxed_min_rating', t.relaxed_min_rating,
                    'created_at', t.created_at) order by t.seq)
              from private.avelino_turns t where t.consultation_id = consultation.id), '[]'::jsonb));
end;
$$;

revoke all on function public.save_avelino_turn(uuid, integer, text, text[], text, text, jsonb, jsonb, jsonb, boolean,
    jsonb, jsonb, text, text, text, boolean) from public, anon, authenticated;
grant execute on function public.save_avelino_turn(uuid, integer, text, text[], text, text, jsonb, jsonb, jsonb, boolean,
    jsonb, jsonb, text, text, text, boolean) to service_role;
