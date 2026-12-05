# GitHub settings and Wiki publishing

The versioned handbook lives here in `docs/wiki/`. Changes can be reviewed with the application source. The separate GitHub Wiki stores its own pages; merging documentation into the main repository does not copy those pages into the Wiki tab.

## Suggested repository About

- **Description:** ON TIME is a local-first Android attendance tracker for manual punches, shift rules, reminders, reports, and optional cloud sync.
- **Website:** https://github.com/nandurpm/on-time/releases/latest
- **Topics:** `android`, `kotlin`, `jetpack-compose`, `attendance-tracker`, `supabase`, `offline-first`

A repository maintainer can set these from the gear next to **About** on the GitHub Code tab. Do not change visibility, permissions, or licensing as part of this edit.

## Publish the separate Wiki

1. Open the repository **Wiki** tab. If empty, create its first page, **Home**. If it already has content, preserve it and review differences before copying.
2. Create the remaining pages with the same slugs as the files here (for example `Getting-Started`). Use `Home.md` as the Wiki home page.
3. The links here use `.md` for browsing the source repo. When putting pages in GitHub Wiki, change internal links to the Wiki route, for example `(Getting-Started.md)` → `(Getting-Started)`. Keep absolute GitHub links as written. Use `_Sidebar.md` for the optional custom sidebar, adjusting its links in the same way.
4. Preview each new page. Verify the Home, sidebar and cross-page links as a signed-out reader and keep private company and attendance information out of the Wiki.
