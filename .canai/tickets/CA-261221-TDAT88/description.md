## Background

The public Canai devlog has stopped updating. The owner customized the website directly on GitHub. The currently published website must remain intact, including all remote customizations.

## Investigation findings

At testing revision `769bfd5`, Canai has successfully published 33 articles to `canai-blog`. The latest confirmed blog revision and accepted website build request both point to `1d68f07`.

The previous publisher fetched the remote `gh-pages` head when necessary and based its updates on that revision. Its last attempted website commit, `1adef0e`, uses `2923989` as its parent and includes the remotely customized homepage, screenshot tour and privacy page. This indicates that remote changes were being retrieved. A website push subsequently failed at 00:10 on 21 December.

The change merged in `5f05daa` removed direct integrated publishing to `gh-pages` and switched to GitHub repository dispatch events. The last inspected custom website workflow only responds to pushes to `gh-pages`. Its homepage preview parser also rejects the new monthly article paths.

The current remote configuration and GitHub Actions execution history remain unverified.

## Required work

1. Inspect the latest remote website history, default branch, Pages deployment configuration and workflow runs. Establish why updates stopped, including whether any remote edits were missed, whether the failed push contributed and whether the publishing migration left the existing website disconnected.
2. Treat the latest remotely maintained website as the authoritative source. Retrieve and reconcile its current state before preparing changes. Preserve subsequent remote edits and detect concurrent changes before publication.
3. Restore automatic integration between `canai-blog` and the existing custom website using the appropriate GitHub Actions workflow. Consume the latest confirmed blog revision and retain the website's existing customization and publishing behavior.
4. Update the homepage preview generation to support both legacy flat article URLs and new year/month article URLs. Preserve working historical links, screenshots, article details and revision metadata.
5. Recover all outstanding articles from the existing published blog history without regenerating reports. Verify that subsequent publications and corrections update the public website automatically.
6. Document the confirmed root cause, recovery procedure and supported approach for independently maintained remote websites.

## Constraints

Preserve the existing homepage design, content, screenshot tour, navigation, styling, assets, privacy page and unrelated customizations. Do not install or overwrite the site with the default homepage. Do not force-push, discard remote history or blindly replace remote files with local copies. Keep generated blog content separate from manually maintained website content.

Inspect the actual remote configuration before deciding which workflow changes are necessary. An accepted build request alone does not establish successful deployment.