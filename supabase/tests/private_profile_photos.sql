-- Use a disposable project with no real photos. Database rows represent fictional metadata.
begin;
insert into storage.buckets (id, name, public) values ('ontime-photo-fixture', 'ontime-photo-fixture', false);
insert into storage.objects (bucket_id, name) values
  ('profile-photos', '26200000-0000-4000-8000-000000000001/avatar.webp'),
  ('profile-photos', '26200000-0000-4000-8000-000000000002/avatar.webp'),
  ('ontime-photo-fixture', 'unrelated.webp');

-- A permissive policy for a different feature must not grant access to these images.
create policy ontime_fixture_broad_read on storage.objects for select to public using (true);
set local role authenticated;
select set_config('request.jwt.claim.sub', '26200000-0000-4000-8000-000000000001', true);
do $$
begin
  assert (select array_agg(name) from storage.objects where bucket_id = 'profile-photos')
    = array['26200000-0000-4000-8000-000000000001/avatar.webp'], 'Account A must only read its own avatar';
  assert (select count(*) from storage.objects where bucket_id = 'ontime-photo-fixture') = 1,
    'Avatar policies must leave unrelated buckets accessible under existing policies';
end $$;
select set_config('request.jwt.claim.sub', '26200000-0000-4000-8000-000000000002', true);
do $$
begin
  assert (select array_agg(name) from storage.objects where bucket_id = 'profile-photos')
    = array['26200000-0000-4000-8000-000000000002/avatar.webp'], 'Account B must only read its own avatar';
end $$;
reset role;
select set_config('request.jwt.claim.sub', '', true);
set local role anon;
do $$
begin
  assert (select count(*) from storage.objects where bucket_id = 'profile-photos') = 0,
    'Anonymous devices must not read either avatar';
end $$;
rollback;
