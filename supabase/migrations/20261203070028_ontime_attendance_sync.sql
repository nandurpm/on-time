create schema ontime_private;
revoke all on schema ontime_private from public;
create table public.attendance_records (
  user_id uuid not null references auth.users(id) on delete cascade,
  kind text not null check (kind in ('day','profile','holiday','leave','setting','correction')),
  record_key text not null,
  body jsonb not null check (jsonb_typeof(body)='object'),
  revision bigint not null check(revision>0),
  primary key (user_id,kind,record_key)
);
-- Append-only. A rejected write retains the originating device's complete proposal.
create table public.attendance_changes (
  revision bigint generated always as identity primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  mutation_id uuid not null,
  kind text not null,
  record_key text not null,
  body jsonb not null,
  base_revision bigint not null,
  issue text,
  received_at timestamptz not null default now(),
  unique(user_id,mutation_id)
);
create index attendance_changes_by_owner on public.attendance_changes(user_id,revision);
alter table public.attendance_records enable row level security;
alter table public.attendance_changes enable row level security;
revoke all on public.attendance_records, public.attendance_changes from public,anon,authenticated;
grant select on public.attendance_records, public.attendance_changes to authenticated;
create policy own_records on public.attendance_records for select to authenticated using (user_id=(select auth.uid()));
create policy own_changes on public.attendance_changes for select to authenticated using (user_id=(select auth.uid()));

create function ontime_private.write_change(p_id uuid,p_kind text,p_key text,p_base bigint,p_body jsonb)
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
      if action_month is null or action_month is distinct from p_body->>'actionMonth'
        or nullif(btrim(p_body->>'reason'),'') is null or
        to_timestamp((p_body->>'at')::bigint / 1000.0)>now()+interval '5 minutes' then
        raise exception 'Invalid correction metadata';
      end if;
      if exists(select 1 from public.attendance_records where user_id=owner_id and kind='correction' and record_key=p_key) then
        problem:=coalesce(problem,'Correction identifier already used');
      end if;
      if (select count(*) from public.attendance_records where user_id=owner_id and kind='correction'
          and body->>'actionMonth'=action_month)>=3 then problem:=coalesce(problem,'Monthly correction limit reached'); end if;
    end if;
  end if;
  insert into public.attendance_changes(user_id,mutation_id,kind,record_key,body,base_revision,issue)
    values(owner_id,p_id,p_kind,p_key,p_body,p_base,problem) returning * into event;
  if problem is null then
    insert into public.attendance_records values(owner_id,p_kind,p_key,p_body,event.revision)
    on conflict(user_id,kind,record_key) do update set body=excluded.body,revision=excluded.revision;
    if p_kind='correction' then
      insert into public.attendance_records values(owner_id,'day',effective_key,day_body,event.revision)
      on conflict(user_id,kind,record_key) do update set body=excluded.body,revision=excluded.revision;
    end if;
  end if;
  return jsonb_build_object('revision',event.revision,'issue',problem);
end $$;
-- Keep privileged bodies outside the exposed schema. Wrappers grant only the intended RPCs.
grant usage on schema ontime_private to authenticated;
revoke all on function ontime_private.write_change(uuid,text,text,bigint,jsonb) from public;
grant execute on function ontime_private.write_change(uuid,text,text,bigint,jsonb) to authenticated;
create function public.ontime_write(p_id uuid,p_kind text,p_key text,p_base bigint,p_body jsonb)
returns jsonb language sql security invoker set search_path='' as $$
  select ontime_private.write_change(p_id,p_kind,p_key,p_base,p_body)
$$;
revoke all on function public.ontime_write(uuid,text,text,bigint,jsonb) from public,anon;
grant execute on function public.ontime_write(uuid,text,text,bigint,jsonb) to authenticated;
create function ontime_private.delete_self() returns void language plpgsql security definer set search_path='' as $$
begin
  if auth.uid() is null or not exists (select from auth.sessions where id=(auth.jwt()->>'session_id')::uuid and user_id=auth.uid()) then
    raise exception 'Current authenticated session required';
  end if;
  delete from auth.users where id=auth.uid();
end $$;
revoke all on function ontime_private.delete_self() from public;
grant execute on function ontime_private.delete_self() to authenticated;
create function public.ontime_delete_account() returns void language sql security invoker set search_path='' as $$
  select ontime_private.delete_self()
$$;
revoke all on function public.ontime_delete_account() from public,anon;
grant execute on function public.ontime_delete_account() to authenticated;
