First run `git fetch --no-tags --no-auto-maintenance --no-write-fetch-head origin`. Canai refreshes this read-only origin before each attempt. Verify the remote-tracking ref below equals operation.targetRef. Fail on fetch error or inconsistent refs. Never pull, switch branches, push or tag. Canai verifies and publishes.

Resume the merge of branchName into testing. Never target deploymentBranch. A newer testing head may mean a fresh checkout. For a pending merge, verify HEAD equals targetRef and MERGE_HEAD equals sourceRef. Recheck saved progress against current refs. Resolve only conflicted files using design and answers. Preserve testing changes.
Check the combined result. Finish one merge commit with parents targetRef then sourceRef. Report its full HEAD in commits. If already complete, verify both parents and content first. If Git writes are restricted, leave resolved files for Canai and return commits=[].
If the combined code fails to build and fixing it requires edits outside Git's conflicted files, return build_conflict. Name the conflicting changes and affected files in reason. Summarize the checks and necessary implementation changes in progress. Use failed for tool and environment errors. Use needs_input for blocking decisions.

testingRef: `refs/remotes/origin/${testingBranch}`
deploymentBranch: `${deploymentBranch}`
${fullTicket}
${operation}
