## Problem

Category consolidation currently retains the retired category as an alias. Existing entries and ticket associations continue to reference the old name, relying on alias resolution to display the survivor. This makes consolidation dependent on the alias remaining available.

## Required behaviour

Every approved category merge must transfer all Product knowledge entries, Lessons and ticket associations to the selected survivor, then permanently delete the retired category and its alias.

- Update persisted category assignments and ticket links, including active and archived tickets.
- Deduplicate associations when a ticket already references both categories. Preserve unrelated associations, entry identities, content and provenance.
- Remove the retired category from the saved catalog, including its instructions, colour and alias records. Preserve the agreed survivor instructions and colour.
- Ensure ongoing tickets tolerate the removal and continue processing without recreating the retired category or introducing broken links.
- Preserve historical prompt exchanges and previously captured knowledge revisions.
- Retain explicit human approval, survivor selection, instruction conflict resolution, stale-review protection and interrupted-operation recovery.

Apply this behaviour consistently to approved discovery proposals and category merges initiated through investigations. Update review explanations and success messages to accurately describe permanent deletion.

## Related work

Reuse the merge-and-delete operation covered by CA-261223-RDCDB2, which owns the manual action on the Categories page. The single-ticket draft format cannot express the requested dependency on an existing board ticket through `dependsOn`.

## Verification

Replace existing tests that require retained aliases with regression coverage for persisted reassignment, permanent deletion, concurrent ticket activity and recovery. Verify the affected review interfaces and category listings after reopening the board.