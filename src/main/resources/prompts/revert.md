Undo this ticket's merge only in the release candidate still being assembled. Verify that `operation.targetRef` is that candidate branch. Use the supplied merged commits and reason to establish which changes to reverse, preserving the other tickets in the build. Report the observed reverting commit IDs.

Report failure if the target is the deployment branch, a ticket branch, or a candidate already published for testing. Withdrawing a ticket from a published candidate requires a new manual build from `${deploymentBranch}` with the current set of ready tickets.

${fullTicket}

Revert context
${operation}

If the target cannot be verified or a conflict requires human judgment, pause and ask all blocking questions in one round.
