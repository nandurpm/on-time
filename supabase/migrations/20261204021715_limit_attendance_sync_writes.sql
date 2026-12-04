create table if not exists ontime_private.write_budget (
  owner_id uuid primary key references auth.users(id) on delete cascade,
  window_start timestamptz not null,
  writes integer not null check (writes > 0)
);
alter table ontime_private.write_budget enable row level security;
revoke all on ontime_private.write_budget from public, anon, authenticated;

alter function ontime_private.write_change(uuid,text,text,bigint,jsonb) rename to write_change_unlimited;
revoke all on function ontime_private.write_change_unlimited(uuid,text,text,bigint,jsonb) from public, anon, authenticated;

create function ontime_private.write_change(p_id uuid,p_kind text,p_key text,p_base bigint,p_body jsonb)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
  caller uuid := auth.uid();
  bucket timestamptz := date_trunc('minute', statement_timestamp());
  current_count integer;
begin
  if caller is null then raise exception 'Sign in required'; end if;
  insert into ontime_private.write_budget as budget(owner_id,window_start,writes)
  values(caller,bucket,1)
  on conflict(owner_id) do update set
    window_start=excluded.window_start,
    writes=case when budget.window_start=excluded.window_start then budget.writes+1 else 1 end
  returning writes into current_count;
  if current_count > 240 then
    raise sqlstate 'PT429' using message='Attendance sync limit reached. Retry shortly.';
  end if;
  return ontime_private.write_change_unlimited(p_id,p_kind,p_key,p_base,p_body);
end;
$$;
revoke all on function ontime_private.write_change(uuid,text,text,bigint,jsonb) from public, anon;
grant execute on function ontime_private.write_change(uuid,text,text,bigint,jsonb) to authenticated;

create or replace function public.ontime_write(p_id uuid,p_kind text,p_key text,p_base bigint,p_body jsonb)
returns jsonb language sql security invoker set search_path='' as $$
  select ontime_private.write_change(p_id,p_kind,p_key,p_base,p_body);
$$;
