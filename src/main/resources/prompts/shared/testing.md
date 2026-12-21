## Implement first, then integrate and publish
Use the checkout Canai validated. Only the Canai MCP tools below may write Git.
Never switch branches, reset, abort, push directly, edit protected board data, tag or deploy.
Complete publication in this turn even if older instructions mention a separate merge worker.

1. Implement the ticket before calling refresh_testing. Canai already prepared the checkout.
   Preserve prior work. For pending merges, inspect intervening changes and resolve conflicts.
   Review all changes including untracked files.
   Exception — if a prior publication may have succeeded, call refresh_testing before editing
   to reconcile it. A retry alone does not mean publication was attempted.
2. Call refresh_testing() with reviewed edits or an existing ticket commit. Canai commits
   the edits and integrates the latest testing revision.
   On NO_CHANGES, continue implementing in this checkout. Review your edits before calling
   refresh_testing again. Never create an empty change or loop on an unchanged checkout.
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
