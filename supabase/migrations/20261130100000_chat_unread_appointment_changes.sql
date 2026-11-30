-- The number on each conversation counts what is still unattended there: messages not read and appointment changes
-- not seen (notices of kind 'appointment' of that conversation). Opening the conversation attends all of it, so it
-- also marks those notices read and the Avisos tab count drops with it.

create or replace function public.mark_conversation_read(p_conversation_id uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    seen timestamptz;
begin
    perform public.current_account();
    if not exists (select 1 from public.conversations c where c.id = p_conversation_id
        and actor in (c.client_id, c.professional_id)) then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    select coalesce(max(m.created_at), clock_timestamp()) into seen
      from public.chat_messages m where m.conversation_id = p_conversation_id;
    insert into public.conversation_reads(conversation_id, user_id, last_read_at)
      values (p_conversation_id, actor, seen)
      on conflict (conversation_id, user_id) do update
      set last_read_at = greatest(public.conversation_reads.last_read_at, excluded.last_read_at);
    update private.notices n set read_at = now()
     where n.recipient_id = actor and n.kind = 'appointment' and n.read_at is null
       and n.payload->>'conversation_id' = p_conversation_id::text;
end;
$$;
revoke all on function public.mark_conversation_read(uuid) from public, anon;
grant execute on function public.mark_conversation_read(uuid) to authenticated;

create or replace function public.conversation_inbox()
returns jsonb language plpgsql stable security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
begin
    perform public.current_account();
    return coalesce((
        select jsonb_agg(jsonb_build_object(
            'id', c.id, 'profile_id', c.profile_id, 'client_id', c.client_id,
            'professional_id', c.professional_id, 'name', c.name, 'created_at', c.created_at,
            'client_name', n.name,
            'unread_count', (select count(*) from public.chat_messages m
                where m.conversation_id = c.id and m.author_id <> actor
                  and m.created_at > coalesce(r.last_read_at, '-infinity'))
              + (select count(*) from private.notices x
                where x.recipient_id = actor and x.kind = 'appointment' and x.read_at is null
                  and x.payload->>'conversation_id' = c.id::text),
            'last_message_at', (select max(m.created_at) from public.chat_messages m
                where m.conversation_id = c.id)
        ) order by coalesce((select max(m.created_at) from public.chat_messages m
                where m.conversation_id = c.id), c.created_at) desc, c.id)
        from public.conversations c
        left join public.account_names n on n.user_id = c.client_id
        left join public.conversation_reads r on r.conversation_id = c.id and r.user_id = actor
        where actor in (c.client_id, c.professional_id)
    ), '[]'::jsonb);
end;
$$;
revoke all on function public.conversation_inbox() from public, anon;
grant execute on function public.conversation_inbox() to authenticated;
