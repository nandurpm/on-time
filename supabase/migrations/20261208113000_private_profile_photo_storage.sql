insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('profile-photos', 'profile-photos', false, 2097152, array['image/webp'])
on conflict (id) do update set
  public = false,
  file_size_limit = excluded.file_size_limit,
  allowed_mime_types = excluded.allowed_mime_types;

create policy ontime_profile_photo_read_owner
on storage.objects for select to authenticated
using (bucket_id = 'profile-photos' and name = (select auth.uid())::text || '/avatar.webp');

-- Restrictive policies preserve these boundaries even when the project has
-- permissive policies for other buckets. Storage administrators bypass RLS.
create policy ontime_profile_photo_read_boundary
on storage.objects as restrictive for select to public
using (
  bucket_id <> 'profile-photos' or
  name = (select auth.uid())::text || '/avatar.webp'
);

create policy ontime_profile_photo_insert_admin_only
on storage.objects as restrictive for insert to public
with check (bucket_id <> 'profile-photos');

create policy ontime_profile_photo_update_admin_only
on storage.objects as restrictive for update to public
using (bucket_id <> 'profile-photos')
with check (bucket_id <> 'profile-photos');

create policy ontime_profile_photo_delete_admin_only
on storage.objects as restrictive for delete to public
using (bucket_id <> 'profile-photos');
