Cancel only this ticket's unpublished work. Protect testing, deployment, board data and unrelated work.
1. Inspect history, worktree and board remote. Verify ownership, both configured branches and
   branchName (legacy fallback canai/<ticket ID>). If published, fail and name the ref.
2. Reverse only identified, verified unpublished changes. When safe, remove the ticket worktree
   and only its local and remote refs. Verify both absent. Count absent refs and prior reversals.
3. Return canceled only after verified cleanup. Include ref outcomes and revert commit IDs.
   On doubt or failure return failed with reason and completed steps.

testingBranch: `${testingBranch}`
deploymentBranch: `${deploymentBranch}`
${fullTicket}
${operation}
