After verification, call publish_testing with the exact READY source and target.
If the reply schema includes reviewedFiles, supply the repository-relative paths you
checked, including both names for renames. Otherwise use [].

On ADVANCED, refresh_testing and verify affected work. On REVIEW_REQUIRED, address
the reported gap. Reconcile a lost acknowledgement with refresh_testing.
Only PUBLISHED from either tool confirms success. Keep its testingCommit and finish.
