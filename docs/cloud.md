# ON TIME cloud setup

The dedicated Supabase project is **on-time**, ref `ngebudikcemqgxpgozld`. Migration `20261203070028_ontime_attendance_sync.sql` is already listed in this project's migration history. For a fresh development instance, apply the repository migrations in order. The SQL regression script in `supabase/tests/attendance_sync.sql` uses two synthetic identities and rolls back all test rows.

## Google OAuth

1. In Google Cloud, configure the OAuth consent screen. If the consent screen is in Testing, add the Google accounts you will use as test users.
2. Create a **Web application** OAuth client. Add `https://ngebudikcemqgxpgozld.supabase.co/auth/v1/callback` to its authorized redirect URIs.
3. In the dedicated project's [Google provider settings](https://supabase.com/dashboard/project/ngebudikcemqgxpgozld/auth/providers), enable Google and enter that client's ID and secret.
4. In [URL Configuration](https://supabase.com/dashboard/project/ngebudikcemqgxpgozld/auth/url-configuration), add `dev.ontime://auth/callback` to Redirect URLs. Google redirects to Supabase first, then Supabase returns the authorization code to the app, which exchanges it using PKCE.
5. Put the project URL and public client key in the GitHub Actions repository variables `SUPABASE_URL` and `SUPABASE_ANON_KEY` if you need to override the checked-in public client defaults. Keep OAuth and service-role secrets in the provider dashboards.

## Device checks

On two clean installs, sign in with the same disposable account. Record and sync a punch on one device, then confirm it appears on the second. Repeat with both devices offline and with different punch times for the same date. Reconnect them, confirm the conflicting proposal remains available, then resolve from Profile → Cloud Sync. Confirm that a fourth correction in one calendar month is rejected by the server even if it was entered offline on the other device.

With another disposable Google account, confirm that the first account's punches never appear. Test cloud deletion on a disposable account only. Cloud deletion removes the remote account and its records. The app retains local records on the device.

The Saturday OT default is provisional. C-OFF conversion needs a configured minutes-per-day value. Reports use actual local records. The default attendance percentage is (full-day equivalents + half-day equivalents) divided by scheduled working days, multiplied by 100. Paid leave inclusion is configurable.
