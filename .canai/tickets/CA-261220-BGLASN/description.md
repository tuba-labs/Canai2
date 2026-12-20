## Problem

CA-261220-BXHW8H completed implementation at commit `20d6243`, based directly on testing commit `55fddab`. It remains in Needs input with the underlying workflow step MERGING, before a merge target was recorded or a merge agent invoked.

Its implementation moved the DeviceTokenRejected class into RequestDeclined and changed its superclass. The original standalone declaration was removed. Replaying the changes introduced by the indirect prerequisite CA-261220-4FPPLD would restore the old declaration alongside several overlapping edits.

GitDependencyChange classifies this combination as inconclusive. DependencyCheckout consequently blocks processing. Refresh from testing is unavailable because the checkout is current, and MergeRework requires a recorded merge failure. The ticket has no suitable recovery action.

The existing dependency verification also runs against testing for subsequent tickets, so bypassing the check once could leave CA-261220-ULE5HE blocked by the same refactoring.

## Improve prerequisite verification

Improve GitDependencyChange, GitMergeCli and the dependency workflow to distinguish retained changes, genuinely missing or reverted changes, outdated checkouts and ambiguous changes requiring review.

Recognize legitimate subsequent development automatically where the evidence is sufficient, including overlapping edits, file moves and relocation of functionality. Preserve protection against genuine rollbacks, including external reversions that retain the original merge in Git history. Commit ancestry alone is insufficient.

Use structured verification outcomes that distinguish ambiguous changes from unavailable Git history, operational failures and invalid dependency records. Preserve enough evidence to explain which prerequisite and changes caused the decision.

Apply consistent verification during scheduling, claiming work, resuming, merge preparation, publication and board reporting. Preserve the existing safe refresh behavior for genuinely outdated checkouts.

## Manual recovery

When prerequisite changes are genuinely ambiguous, provide a review action from Needs input and the ticket details. Show the affected prerequisite, relevant revisions, changed files, relevant diff and a clear explanation of the uncertainty.

Offer two actions:

- **Approve changes and continue** accepts the specific reviewed change and resumes the normal workflow from the preserved implementation.
- **Return to implementation** preserves the existing work and allows the implementation agent to correct the disputed changes, receiving the dependency evidence and review feedback. Ensure the same unresolved ambiguity cannot prevent the correction attempt from starting.

Keep the existing workflow status and step while awaiting review. Use the existing board attention conventions and the ui-design skill. Keep the review usable on desktop and narrow screens.

Approval must be limited to the reviewed prerequisite revision and relevant changes. Record the decision and supporting evidence in durable ticket history using the existing ticket child persistence and transaction patterns. Preserve it across application restarts and make it available when verifying the resulting testing revision and subsequent dependent tickets.

Revalidate the submitted decision against current ticket, checkout and dependency evidence. Reject stale or conflicting submissions. Require renewed verification when relevant changes invalidate an approval. Unrelated work on testing should not repeatedly invalidate an otherwise applicable decision.

Preserve all other dependency checks, normal merge verification, conflict handling, publication safeguards and manual testing. Do not introduce a general force merge, force push or permanent dependency bypass. Confirmed missing or reverted prerequisites, failed manual tests, canceled prerequisites and inaccessible Git evidence must remain blocking.

## Existing tickets and regression coverage

Support tickets already stranded in this state, including an existing MERGING checkpoint with a published implementation source and no recorded merge target. Resolution must preserve the original implementation, exchanges and history without requiring ticket recreation or manual editing of board data.

Use CA-261220-BXHW8H, CA-261220-4FPPLD and CA-261220-ULE5HE as regression scenarios. Reproduce their relevant Git history and workflow state with isolated fixtures. Cover the existing overlapping-edit and rollback scenarios introduced by CA-261220-BRNMHD.

The design should establish which refactoring evidence is sufficiently reliable for automatic acceptance and how reviewed changes remain identifiable through subsequent merges without concealing later genuine reversions.