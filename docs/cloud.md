# ON TIME cloud setup

The dedicated Supabase project is **on-time**, ref `ngebudikcemqgxpgozld`. Migration `20261203070028_ontime_attendance_sync.sql` is already listed in this project's migration history. For a fresh development instance, apply the repository migrations in order. The SQL regression script in `supabase/tests/attendance_sync.sql` uses two synthetic identities and rolls back all test rows.

## GitHub OAuth

1. In GitHub developer settings, register an OAuth App for ON TIME. Use the repository URL as the homepage and `https://ngebudikcemqgxpgozld.supabase.co/auth/v1/callback` as the authorization callback URL.
2. In the dedicated project's [provider settings](https://supabase.com/dashboard/project/ngebudikcemqgxpgozld/auth/providers), enable GitHub with that OAuth app's client ID and secret.
3. In [URL Configuration](https://supabase.com/dashboard/project/ngebudikcemqgxpgozld/auth/url-configuration), add `dev.ontime://auth/callback` to Redirect URLs. Supabase returns the authorization code to the Android app for exchange using PKCE.
4. Use **Continue with GitHub** and a GitHub account with a verified email. ON TIME requests `user:email` for private email addresses and does not request repository access.
5. Put the project URL and public client key in the GitHub Actions repository variables `SUPABASE_URL` and `SUPABASE_ANON_KEY` if you need to override the checked-in public client defaults. Keep OAuth and service-role secrets in the provider dashboards.

## Email and password

On the welcome screen or in **Profile → Cloud account**, choose **Create account** and enter an email and a new password. If the project requires confirmation, open the verification email, return to ON TIME, and sign in with the same email and password. Until sign-in succeeds, attendance stays in the local profile. A profile linked to an existing cloud account must continue using that account.

For general public sign-ups, configure [production SMTP in Supabase](https://supabase.com/docs/guides/auth/auth-smtp) and a valid Site URL for the browser page shown after confirming an email. Supabase’s default mail service only sends to authorized project team addresses. Do not disable email confirmation to work around delivery restrictions. Before publishing, test creation and confirmation with a permitted disposable inbox and verify a sign-in and attendance sync on a fresh device.

## Device checks

On two clean installs, sign in with the same disposable account. Record and sync a punch on one device, then confirm it appears on the second. Repeat with both devices offline and with different punch times for the same date. Reconnect them, confirm the conflicting proposal remains available, then resolve from Profile → Cloud Sync. Confirm that a fourth correction in one calendar month is rejected by the server even if it was entered offline on the other device.

With another disposable GitHub account, confirm that the first account's punches never appear. Test cloud deletion on a disposable account only. Cloud deletion removes the remote account and its records. The app retains local records on the device.

The default Saturday OT start is 15:30. New records credit only completed overtime hours. C-OFF conversion needs a configured minutes-per-day value. Reports use actual local records. The default attendance percentage is (full-day equivalents + half-day equivalents) divided by scheduled working days, multiplied by 100. Paid leave inclusion is configurable.

## Sync history retention

Keep attendance changes for the lifetime of the account. The append-only stream
is the replay source for offline devices and the server's idempotency record for
retries. Do not add a time-based DELETE job against it: a device could miss a
correction or deletion, and a retried mutation could be applied twice. Account
deletion still removes that account's data.

Before adopting a time limit, add an owner-scoped full snapshot and a
minimum-valid cursor. A device behind that cursor must rebuild the synced view
without dropping unsent edits. Keep deletion markers and mutation receipts long
enough for supported offline clients, and test an offline edit, a replayed
mutation and a deletion across the compaction boundary before enabling pruning.
The write-rate budget is separate from this retention policy.
