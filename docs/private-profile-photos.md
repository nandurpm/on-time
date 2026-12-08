# Private ON TIME profile photos

An administrator can provision an optional avatar for a signed-in account. The app reads
only that account's exact object, `profile-photos/<Auth user UUID>/avatar.webp`. It caches
the valid image for offline use in Android's no-backup directory and clears it on sign-out
or account deletion. A valid image the user selected on their own device takes
precedence. No photo or path is written to the attendance table or attendance exports.

## Stage before production
1. Apply the private profile photo Storage migration to a disposable Supabase project. It provisions a private bucket with a 2 MiB WebP limit and defines an owner read policy.
2. Run `supabase/tests/private_profile_photos.sql` on that project and review existing storage policies before promoting the migration. Clients may only read the exact avatar object associated with their account.
3. Verify the target account UUID using your authorized admin workflow. Upload a real
   WebP, at most 2048 pixels per side and 2 MiB, under `<UUID>/avatar.webp`. Use a placeholder
   only when it is understood not to be a real photo. Do not include a name in the path.
4. Verify that the correct user can download it and an anonymous client and a second signed-in
   user cannot. In the app, check fresh sign-in, Home and Profile, offline reopen, local-photo
   priority, missing file, sign-out, and re-sign-in. Verify attendance still works offline.
5. The cloud photo is a private admin-managed object. When an account is deleted, remove its
   object separately from the Storage dashboard using that same verified UUID. The Android
   app deletes its cached copy but must not be granted permission to delete Storage objects.



The app uses the authenticated Storage download endpoint with the existing signed-in
user's access token. It does not embed a privileged key or create a public URL.
