Resume this ticket's merge within the same manually started release candidate build. Use the answered interview round and the saved checkpoint. Verify that `operation.sourceRef` is the recorded commit of `${ticket.branchName}` and `operation.targetRef` is the candidate branch for this build. If either ref is missing, or the target is `${deploymentBranch}`, a ticket branch, or an already published candidate, report failure.

Keep the recorded source revision and preserve the changes of other tickets already included in the candidate. Report the resulting merge and the observed commit IDs. If a human decision still blocks the merge, ask all blocking questions together and record the exact progress.

${fullTicket}

Merge checkpoint
${operation}
