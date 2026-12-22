Deleting a knowledge category can currently fail with “The board is busy. Try again.” even when the concurrent activity has no connection to the category.

`CategoryRemoval.remove()` acquires the knowledge catalog lock and then requests an exclusive board checkpoint. The checkpoint uses `tryLock()`, so even an unrelated ticket read or write can immediately prevent deletion.

Allow category removal to proceed during unrelated ticket activity. Cover both deleting all entries and moving them to an existing or new category before deletion, including deletion of empty categories.

Preserve protection against concurrent catalog modifications, stale reviews, incomplete board synchronization and deadlocks. Board synchronization already acquires the knowledge catalog lock. Account for this when determining the required synchronization boundaries.

Retain existing deletion and recovery semantics. Preserve ticket links, report unresolved links in Problems, retain moved entry identities and leave destination settings unchanged.

Keep the change scoped to category removal. Leave category consolidation and unrelated board operations unchanged.

**Open questions**

- Can category removal safely rely on the existing catalog synchronization and revision validation alone, or is a narrower additional lock required?