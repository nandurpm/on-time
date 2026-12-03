# ON TIME cloud setup

The dedicated Supabase project is **on-time**, ref `ngebudikcemqgxpgozld`. Migration `20261203070028_ontime_attendance_sync.sql` is already listed in this project's migration history. For a fresh development instance, apply the repository migrations in order. The SQL regression script in `supabase/tests/attendance_sync.sql` uses two synthetic identities and rolls back all test rows.

## GitHub OAuth

1. In GitHub developer settings, register an OAuth App for ON TIME. Use the repository URL as the homepage and `https://ngebudikcemqgxpgozld.supabase.co/auth/v1/callback` as the authorization callback URL.
2. In the dedicated project's [provider settings](https://supabase.com/dashboard/project/ngebudikcemqgxpgozld/auth/providers), enable GitHub with that OAuth app's client ID and secret.
3. In [URL Configuration](https://supabase.com/dashboard/project/ngebudikcemqgxpgozld/auth/url-configuration), add `dev.ontime://auth/callback` to Redirect URLs. Supabase returns the authorization code to the Android app for exchange using PKCE.
4. Use **Continue with GitHub** and a GitHub account with a verified email. ON TIME requests `user:email` for private email addresses and does not request repository access.
5. Put the project URL and public client key in the GitHub Actions repository variables `SUPABASE_URL` and `SUPABASE_ANON_KEY` if you need to override the checked-in public client defaults. Keep OAuth and service-role secrets in the provider dashboards.

## Device checks

On two clean installs, sign in with the same disposable account. Record and sync a punch on one device, then confirm it appears on the second. Repeat with both devices offline and with different punch times for the same date. Reconnect them, confirm the conflicting proposal remains available, then resolve from Profile → Cloud Sync. Confirm that a fourth correction in one calendar month is rejected by the server even if it was entered offline on the other device.

With another disposable GitHub account, confirm that the first account's punches never appear. Test cloud deletion on a disposable account only. Cloud deletion removes the remote account and its records. The app retains local records on the device.

The Saturday OT default is provisional. C-OFF conversion needs a configured minutes-per-day value. Reports use actual local records. The default attendance percentage is (full-day equivalents + half-day equivalents) divided by scheduled working days, multiplied by 100. Paid leave inclusion is configurable.
