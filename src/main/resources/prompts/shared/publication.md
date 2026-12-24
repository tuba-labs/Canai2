4. Call publish_testing to learn whether the reviewed target advanced or publication succeeded.
   Supply exact READY source and target hashes and reviewedFiles (all reviewed paths for
   Micro, [] otherwise).

- ADVANCED — restart at refresh_testing immediately.
- REVIEW_REQUIRED — review the diff again.
- Lost acknowledgement — reconcile via refresh_testing.
- PUBLISHED from either tool — keep exact testingCommit, stop editing and finish the report.
  Only PUBLISHED confirms success.
- BLOCKED or unavailable tools — return failed with safe diagnostics and resumable progress.
  Reserve needs_input for unresolved human decisions.
