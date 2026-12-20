## Background

The existing **Create default homepage** action silently preserves an existing Canai installation. Repeating the action can return HTTP 204 without changing anything on GitHub. The generated homepage currently contains a static link to the development blog, while the build script only generates navigation and assembles the blog under `/devblog/`.

The owner wants a warning that this will replace the content. Then if approved create a ticket that replaces the existing homepage  and have subsequent blog publications automatically populate the homepage with recent articles. The populate should be done on github side via gitput build actions or similar.

article files should also be under subfolders per month, ie 20206/12/ticeketid.html or similar

## Homepage installation and replacement

Keep the Project homepage section discoverable under Board settings → Publishing & notifications → Development blog. Explain the integrated publishing requirement when unavailable. Preserve the explicit, one-way migration from standalone publishing.

Provide an explicit **Replace default homepage…** action alongside the existing safe creation and download options. Support replacement when the complete installation already exists, when files have been customized and when an existing installation is incomplete.

Before writing, show a confirmation identifying the repository, default branch and exact files that will be created or overwritten. Warn that customizations to those files will be lost and that deploying the generated website can replace the entire live Pages site. Provide **Cancel** and **Overwrite and push** actions.

Replace only the five generated setup files covering the homepage, stylesheet, build script, setup notes and Pages workflow. Publish them together in a normal Git commit on the default branch. Preserve unrelated repository files, existing blog history and the standalone branch. Never force-push. Reject stale confirmations when the reviewed branch revision has changed. Retain branch protection and unsafe-path safeguards.

## Automatically embed recent articles

Extend the bundled homepage and build script to include a generated **Latest development updates** section directly on the root homepage. Show recent published articles in reverse publication order with titles, dates, short previews and working links to the full articles. Retain a link to the complete development blog.

Generate this section during the GitHub Actions build using the published content from `canai-blog`. Prefer a stable structured representation of public article metadata where practical. Reuse the existing publication catalog and preview information. Keep all private ticket data excluded.

Provide an explicit insertion marker in the editable homepage template. Each build updates the generated section in the deployment output while preserving the owner's introduction, layout, styling, navigation and additional pages. Ordinary blog publication must never reinstall the homepage or overwrite its editable sources.

Support empty blogs, existing published articles, new publications and corrections without duplicate entries. Keep relative links working for project sites and owner sites.

Preserve the existing build triggers for confirmed blog publications, website changes and manual execution. Keep the downloadable setup package synchronized with the installed version.

## Feedback and failure handling

Show visible progress while creating or replacing the homepage. Report whether files were committed, already identical, skipped or rejected. Include a link to the resulting commit when available. Distinguish successful installation, build request acceptance and completed deployment.

Make permission failures, conflicting files, branch protection and failed GitHub requests actionable. Preserve useful sanitized failure details instead of presenting every GitHub authorization failure as a missing permission approval. Avoid exposing credentials. Ensure repeated failures provide visible feedback.

Document the GitHub App permissions, GitHub Actions Pages source requirement, replacement consequences, customization markers and recovery through Git history.

## Constraints and design decisions

Use the existing publishing services, GitHub App integration and website build workflow. Keep additional Workflows write permission isolated to installation and replacement. Follow the ui-design skill for settings changes.

Automatic homepage replacement when enabling publishing is excluded. Existing custom websites must remain supported without installing the default homepage. No automatic deletion of unrelated content or historical backfill of unpublished tickets.

Determine the appropriate number of recent articles and preview length during design review. Consider the existing homepage layout and mobile readability.

Verify the installation and replacement paths with GitHub test doubles, exercise the generated website build with representative published articles, and verify the settings interactions and deployed output in a browser.