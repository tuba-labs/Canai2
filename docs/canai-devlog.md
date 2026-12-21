# Canai's custom devlog

The [Canai website](https://www.tubalabs.org/Canai2/) is maintained on
`gh-pages`. Keep **Settings → Pages → Deploy from a branch** at
`gh-pages` and `/ (root)`. Leave the custom domain and the existing
`landing.yml` push workflow in place. Do not install the default homepage.

## December 2026 interruption

* [Website commit b18587b](https://github.com/tuba-labs/Canai2/commit/b18587b)
  included 23 posts from `canai-blog` at `b8295aa`. The
  [homepage run](https://github.com/tuba-labs/Canai2/actions/runs/50692319090)
  produced `2923989`. The [branch Pages run](https://github.com/tuba-labs/Canai2/actions/runs/50692336313)
  succeeded at 23:04:55 UTC on December 20. Deployment `8713001053` and
  the live root and log agreed on the newest entry, `CA-261220-ZYT2W8`.
  The public Pages settings API returned 404 without authentication. The
  deployment ref, served root files and dynamic build identify the effective
  source. The new workflow also checks the authenticated settings before writing.
* The former publisher fetched remote changes. The attempted website commit
  `1adef0e` has parent `2923989`, including the tour from `c39cb21` and
  privacy changes from `fc9594d`. Its five changed files cover only the new
  article `CA-261220-4KUGQM`, its details at both locations and the log index.
  The application logged a website push failure at 00:10:53 Oslo time on
  December 21. The log does not identify the transport or server cause.
  The remote stayed at `2923989`. No later website edits were missing.
* Testing merge `5f05daa` retired that direct push. Canai now sends a
  [repository dispatch](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#repository_dispatch)
  after confirming the blog. The default branch `main` had already
  [reverted its old artifact workflow](https://github.com/tuba-labs/Canai2/commit/e7b0df2).
  Five earlier dispatch runs failed, including a [successful build with a failed deploy](https://github.com/tuba-labs/Canai2/actions/runs/50667283228).
  None ran after the migration. The remaining homepage workflow responds
  only to pushes on `gh-pages`. Its flat-only parser would also reject a
  monthly path once the log was copied.
* By inspection on December 21 the confirmed blog, remote branch and accepted
  request had advanced from 33 posts at `1d68f07` to 35 at `629baf3`.
  The public log still had 23. The missing 12 include one flat post and
  eleven monthly posts. Both the first missing entry and the latest monthly
  entry returned 404. The accepted request recorded no deployment outcome.
* Later on December 21 the blog advanced from 47 articles at `5813768` to
  48 at `709487d`. The remote blog, confirmed publication and accepted
  request agreed at both checks. Pages still served `2923989` with 23
  articles. All 25 outstanding articles were available in the blog history.

## Recover and verify

1. Check the remote heads of `main`, `gh-pages` and `canai-blog`. Confirm
   the last blog SHA with the publisher's confirmed branch and inspect
   website edits since the last successful deployment. Keep all histories.
   The approved [workflow](../.github/workflows/devlog.yml) and
   [scripts](../scripts/devlog/) must reach **main** through the normal
   release process. Testing alone cannot receive dispatches. The workflow
   needs Contents and Pages write permission and a permitted fast-forward
   to `gh-pages`.
2. Changes to these files on main trigger recovery. To replay a missed
   dispatch or retry a failed build, choose **Actions → Publish Canai devlog
   → Run workflow → main**. No report regeneration or receipt reset is
   needed. Every run reads the latest two branch heads, even for an older
   request. It prepares one tree, checks both heads again and retries a
   rejected push from fresh inputs. A repeat with identical content skips
   the commit and [requests a Pages build](https://docs.github.com/en/rest/pages/pages#request-a-github-pages-build)
   so a missed build can recover.
3. Match the website SHA printed by the run to a successful **pages build
   and deployment** on `gh-pages`. Check the public verification step.
   It compares served bytes for the homepage, index, catalog, newest post
   and changed articles at both URL bases. After a timeout, check for a
   newer deployment, Pages errors or a stale cache before rerunning.
4. Open [the live log](https://www.tubalabs.org/Canai2/devblog/). Compare
   its entries with `articles.json` on the confirmed blog. Each
   `index.html#dream-<uuid>` points to an entry inside **Dreaming** on that
   page. Each `dream-<uuid>.html` opens an accepted finding. Check the
   file at both URL bases and count it separately from automatic records. Follow **Read entry**
   on the homepage and check that it opens the newest article even when
   a Dreaming entry is newer. Try a flat link such as `CA-261220-4KUGQM.html`
   and a monthly link such as `2026/12/CA-261221-M6VSKF.html` under both
   the site root and `devblog/`. Check screenshots, details, the tour and
   privacy link. On the next publication or correction check that a
   `repository_dispatch` run occurs and the article's `canai-revision`
   matches the new blog version. A correction can leave the newest title
   unchanged.

## Maintaining the website

Edit the homepage, navigation, styling, tour and privacy page on the latest
`gh-pages`. Keep one `<!-- latest:start -->` and `<!-- latest:end -->`
pair around the generated preview. The log page has one article list
(`ol.posts`) and optional **Dreaming** disclosures for accepted findings
and automatic approvals. Each has its own list. Keep owner content outside
all generated regions. Reserve `devblog/articles.json`,
`blog.css` and generated ticket and finding files for the publisher. The board's public
URL is the site root, so articles, details, screenshots and CSS appear under
both the root and `devblog/`. The blog branch remains independent.

The sync keeps the previous publisher's commit subject, which records the
source SHA. Preserve that history. It checks ancestry and stops on conflicting
generated files or an unreviewed preview renderer. Compare the remote files
with the last website publication before resolving a conflict. Move owner
content out of generated paths in a reviewed commit. For a customized
`.github/latest.mjs`, reconcile it with `scripts/devlog/latest.mjs`, run
the preview tests and review the exact remote blob before allowing an upgrade.
The upgraded renderer selects the article list independently of Dreaming
and supports flat and monthly links in the existing push workflow.
Never force-push a prepared tree over later edits.

For a local check with Node 22+ and Git, use a disposable clone with both
branch histories fetched. The following writes local Git objects only.

```sh
node --test scripts/devlog/*.test.mjs
site=$(git rev-parse origin/gh-pages)
blog=$(git rev-parse origin/canai-blog)
tree=$(node scripts/devlog/prepare.mjs "$site" "$blog")
git diff --stat "$site" "$tree"
git diff "$site" "$tree" -- index.html devblog/index.html .github/latest.mjs
```
