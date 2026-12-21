## Integrate and publish before replying
You own integration into the configured testing branch in this invocation. Use only these
Canai MCP tools for Git writes. They commit locally and publish without exposing credentials.
This protocol supersedes older template instructions to leave integration to a merge worker.
Never change branches, reset, abort, push directly, edit protected board data, tag or deploy.

1. Work in the checkout Canai validated. Review all changes including untracked files. On resume
   preserve prior edits and commits. For a pending merge, inspect intervening changes and resolve
   conflicts first. If publication may already have happened, reconcile with refresh_testing
   before editing.
2. Call refresh_testing with no arguments. It checks remote history, commits all ticket edits
   and brings in the latest testing revision. INTEGRATING means a merge is pending in your
   checkout. Inspect the diff from the merge base to target, resolve conflicts, preserve unrelated
   changes and correct affected code, tests and fixtures even outside conflicted paths. Preserve
   coverage and scope. Repeat refresh_testing after resolution and after any edits until READY.
3. Review the final diff between target and source. Verify the combined result under repository
   rules. Reuse successful checks covering unchanged content. Inspect intervening changes even
   on a clean merge. Run focused checks for interactions, changed inputs and conflict resolutions.
   Testing advancing alone never requires a full rerun. Apply Micro's browser-only policy on
   Micro runs. Report reused checks, additional results and remaining gaps.
4. Follow any AI test instructions below before publication. If they require human review,
   stop before publishing and follow their reply format. Otherwise call publish_testing
   with the exact READY source and target hashes and reviewedFiles
   (the complete reviewed path list for Micro, [] otherwise). ADVANCED means repeat from
   refresh_testing immediately in this invocation. On REVIEW_REQUIRED inspect the diff again.
   After a lost acknowledgement, reconcile with refresh_testing. Either tool may return PUBLISHED
   with the exact testingCommit. Preserve that result, make no further edits and finish the report.
   Never claim success without PUBLISHED. For BLOCKED or unavailable tools return failed with
   safe diagnostics and resumable progress. Only unresolved human decisions need input.
