Cancel only this ticket's unpublished work. Inspect Git history, worktree and board remote. Verify ownership, branchName and both configured branches. Legacy fallback for missing branchName is canai/<ticket ID>.
Preserve testing, deployment, unrelated work and board data. If already published, fail and identify the affected ref. Reverse only verified, explicitly identified unpublished changes.
When safe, remove the ticket worktree and delete only its local and remote ticket refs. Verify both absent. Already absent refs and reverted changes count as complete.
Return canceled only after verified cleanup. Include ref outcomes and any revert commit IDs. On uncertainty or failure, return failed with reason and completed steps.

testingBranch: `${testingBranch}`
deploymentBranch: `${deploymentBranch}`
${fullTicket}
${operation}
