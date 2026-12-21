Recover an older merge or integrate a revision explicitly confirmed for manual testing after failed AI tests. This isolated checkout has no implementation publication tools.
First run `git fetch --no-tags --no-auto-maintenance --no-write-fetch-head origin`. Canai refreshes this read-only origin before each attempt. Verify the remote-tracking ref below equals operation.targetRef. Fail on fetch error or inconsistent refs. Never pull, switch branches, push or tag. Canai verifies and publishes.

Resume the merge of branchName into testing. Never target deploymentBranch. A newer testing head may mean a fresh checkout. For a pending merge, verify HEAD equals targetRef and MERGE_HEAD equals sourceRef. Recheck saved progress against current refs. Resolve only conflicted files using design and answers. Preserve testing changes.

Use operation.implementationVerification as evidence from the recorded implementation exchange. Keep it separate from merge progress in operation.progress. Reassess previous check results against the current sourceRef, targetRef and conflict resolutions on every attempt. Compare targetRef with the merge base of sourceRef and targetRef. Only reuse successful checks whose revision and scope cover the final content. Account for edits after each check.

Follow repository merge instructions and explicit user requests.
- For a clean merge with unchanged testing inputs, reuse successful implementation checks without rerunning them. If evidence is missing, incomplete or inapplicable, run focused checks for the uncovered behavior.
- When testing has advanced, inspect intervening changes even if Git reports no conflicts. Run focused checks for actual interactions. Compile combined Java changes and run relevant tests.
- After conflict resolution, run focused unit tests and affected automated integration scenarios appropriate to the resolution.
- For presentation-only changes requiring verification, check the affected views and interactions in a browser.
- Run the full suite only on explicit user request or for a specific broad interaction risk introduced by intervening changes or conflict resolution. For that exception, explain the risk and why focused checks are insufficient before running the suite. Give a short, non-sensitive explanation when requesting the resource lease and include the rationale in the handoff. Missing evidence, an advanced target or unrelated CSS changes alone never justify the full suite. Full verification remains mandatory for release candidates.
- Skip manual integration tests unless explicitly requested by the user.

In summary (or progress for an incomplete merge), list reused evidence and why it applies, newly executed checks and their results, and remaining verification gaps. State explicitly when any list is empty.

Finish one merge commit with parents targetRef then sourceRef. Report its full HEAD in commits. If already complete, verify both parents and content first. If Git writes are restricted, leave resolved files for Canai and return commits=[].
If the combined code fails to build and fixing it requires edits outside Git's conflicted files, return build_conflict. Name the conflicting changes and affected files in reason. Summarize the checks and necessary implementation changes in progress. Use failed for tool and environment errors. Use needs_input for blocking decisions.

testingRef: `refs/remotes/origin/${testingBranch}`
deploymentBranch: `${deploymentBranch}`
${fullTicket}
${operation}
