# Cloud and privacy

| Feature | What to know |
| --- | --- |
| **Local attendance** | Manual punches are saved on the device first. Offline punching does not require a cloud account. |
| **Optional sync** | Use the same account on your devices. Conflicting edits may require review in Profile; cloud sync is not proof that each export contains a freshly reconciled record. |
| **Location** | A location fix can be attached to a punch when enabled and available. Review what you share. |
| **Profile photos** | A photo selected on the phone is local. Private cloud profile photos require a build that includes the feature, an approved private bucket and account-scoped access. Uploading a file alone does not enable it. |
| **Backups** | Use **Profile → Backup & restore** and keep the backup and passphrase private. A restore requires a fresh local database; a cloud-linked backup can sync only to its original account. |
| **Deletion** | Account deletion affects cloud data, while local records are retained by the app. An administrator-managed photo needs separate Storage cleanup, as documented in the maintainer setup. |

Never put profile photos, exports, precise locations, credentials, account IDs, or employee information in public issues, pull requests, or the public `notice/` folder.

Maintainers: [cloud configuration](https://github.com/nandurpm/on-time/blob/main/docs/cloud.md) · [private profile photo setup](https://github.com/nandurpm/on-time/blob/main/docs/private-profile-photos.md)
