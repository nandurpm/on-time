-- Enforce the correction quota using the server's receipt month in India time.
-- The client action timestamp remains in the immutable event body for audit and
-- offline history, but cannot be backdated to evade the monthly server limit.
-- Backfill prior accepted corrections from the server-generated event timestamp.
update public.attendance_records r
set body = r.body || jsonb_build_object(
  'serverActionMonth',
  to_char(c.received_at at time zone 'Asia/Kolkata', 'YYYY-MM')
)
from public.attendance_changes c
where r.user_id = c.user_id
  and r.kind = 'correction'
  and c.kind = 'correction'
  and r.record_key = c.record_key
  and c.issue is null
  and r.body->>'serverActionMonth' is null;

create or replace function ontime_private.write_change(p_id uuid,p_kind text,p_key text,p_base bigint,p_body jsonb)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
  owner_id uuid := auth.uid();
  event public.attendance_changes%rowtype;
  existing public.attendance_records%rowtype;
  previously bigint;
  problem text;
  effective_key text;
  day_body jsonb;
  action_month text;
  server_action_month text;
begin
  if owner_id is null then raise exception 'Sign in required'; end if;
  if p_id is null or p_key is null or length(p_key) not between 1 and 180
     or p_kind is null or p_kind not in ('day','profile','holiday','leave','setting','correction')
     or p_base is null or p_base < 0 or p_body is null or jsonb_typeof(p_body)<>'object'
     or octet_length(p_body::text)>65536 then raise exception 'Invalid change'; end if;
  perform pg_advisory_xact_lock(hashtextextended(owner_id::text,0));
  select * into event from public.attendance_changes where user_id=owner_id and mutation_id=p_id;
  if found then
    if (event.kind,event.record_key,event.base_revision,event.body) is distinct from (p_kind,p_key,p_base,p_body)
    then raise exception 'Mutation identifier reused'; end if;
    return jsonb_build_object('revision',event.revision,'issue',event.issue);
  end if;
  effective_key := case when p_kind='correction' then p_body->>'date' else p_key end;
  select * into existing from public.attendance_records where user_id=owner_id and
    kind=case when p_kind='correction' then 'day' else p_kind end and record_key=effective_key;
  previously := coalesce(existing.revision,0);
  if previously<>p_base then problem:='Another device changed this record'; end if;
  if p_kind in ('day','correction') then
    day_body:=case when p_kind='correction' then p_body->'day' else p_body end;
    if (day_body->>'date') is distinct from effective_key or effective_key is null
       or effective_key !~ '^\d{4}-\d{2}-\d{2}$' or day_body->>'inAt' is null
       or (day_body->>'inAt')::bigint <=0 or (day_body->>'outAt')::bigint < (day_body->>'inAt')::bigint then
      raise exception 'Invalid punch times';
    end if;
    if p_kind='day' and existing.revision is not null and
       (existing.body->>'inAt' is distinct from day_body->>'inAt'
       or (existing.body->>'outAt' is not null and existing.body->>'outAt' is distinct from day_body->>'outAt')) then
      problem:=coalesce(problem,'Punch changes require an audited correction');
    end if;
    if p_kind='correction' then
      action_month:=to_char(to_timestamp((p_body->>'at')::bigint / 1000.0) at time zone 'Asia/Kolkata','YYYY-MM');
      server_action_month:=to_char(now() at time zone 'Asia/Kolkata','YYYY-MM');
      if action_month is null or action_month is distinct from p_body->>'actionMonth'
        or nullif(btrim(p_body->>'reason'),'') is null or
        to_timestamp((p_body->>'at')::bigint / 1000.0)>now()+interval '5 minutes' then
        raise exception 'Invalid correction metadata';
      end if;
      if exists(select 1 from public.attendance_records where user_id=owner_id and kind='correction' and record_key=p_key) then
        problem:=coalesce(problem,'Correction identifier already used');
      end if;
      if (select count(*) from public.attendance_records where user_id=owner_id and kind='correction'
          and coalesce(body->>'serverActionMonth',body->>'actionMonth')=server_action_month)>=5 then
        problem:=coalesce(problem,'Monthly correction limit reached');
      end if;
    end if;
  end if;
  insert into public.attendance_changes(user_id,mutation_id,kind,record_key,body,base_revision,issue)
    values(owner_id,p_id,p_kind,p_key,p_body,p_base,problem) returning * into event;
  if problem is null then
    insert into public.attendance_records values(owner_id,p_kind,p_key,
      case when p_kind='correction'
        then p_body || jsonb_build_object('serverActionMonth',server_action_month)
        else p_body end,
      event.revision)
    on conflict(user_id,kind,record_key) do update set body=excluded.body,revision=excluded.revision;
    if p_kind='correction' then
      insert into public.attendance_records values(owner_id,'day',effective_key,day_body,event.revision)
      on conflict(user_id,kind,record_key) do update set body=excluded.body,revision=excluded.revision;
    end if;
  end if;
  return jsonb_build_object('revision',event.revision,'issue',problem);
end $$;
