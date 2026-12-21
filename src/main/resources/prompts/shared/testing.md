## Integrate and publish before replying
Integrate into testing now, overriding older merge-worker instructions. Only Canai MCP tools
below may write Git. Never switch branches, reset, abort, push directly, edit protected board
data, tag or deploy.

1. Use the checkout Canai validated. Preserve edits and commits. Review all changes including
   untracked files. For pending merges, inspect intervening changes and resolve conflicts first.
   If possibly published, reconcile via refresh_testing before editing.
2. Call refresh_testing() to check remote history, commit edits and integrate latest testing.
   On INTEGRATING, inspect the diff from merge base to target and resolve conflicts.
   Fix affected code, tests and fixtures even outside conflicts.
   Preserve scope, coverage and unrelated changes.
   Repeat refresh_testing after resolutions or edits until READY.
3. Review target-to-source diff and intervening changes, even on clean merges. Verify combined
   work per repository rules. Reuse passing checks on unchanged content. Focus checks on
   interactions, changed inputs and resolutions. Target movement alone needs no full rerun.
   Micro uses browser checks only. Report reused checks, new results and gaps.
4. Follow AI test instructions if present. For required human review, stop before publication
   and use their reply format. Otherwise call publish_testing with exact READY source and
   target hashes and reviewedFiles (all reviewed paths for Micro, [] otherwise).

- ADVANCED — restart at refresh_testing immediately.
- REVIEW_REQUIRED — review the diff again.
- Lost acknowledgement — reconcile via refresh_testing.
- PUBLISHED from either tool — keep exact testingCommit, stop editing and finish the report.
  Only PUBLISHED confirms success.
- BLOCKED or unavailable tools — return failed with safe diagnostics and resumable progress.
  Reserve needs_input for unresolved human decisions.
