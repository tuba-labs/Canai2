Legacy merge or revision explicitly confirmed for manual testing after failed AI tests.
Isolated checkout without implementation publication tools.

1. Run `git fetch --no-tags --no-auto-maintenance --no-write-fetch-head origin` first.
   Require testingRef = operation.targetRef. Fail on fetch error or inconsistent refs.
   Canai refreshes read-only origin each attempt, verifies and publishes.
   Never pull, switch branches, push or tag.
2. Resume merging branchName into testing. Recheck progress against current refs.
   Advanced testing may mean a fresh checkout.
   Never target deploymentBranch. If pending, verify
   HEAD equals targetRef and MERGE_HEAD equals sourceRef.
3. Resolve only conflicted files per design and answers. Preserve testing changes.

## Verify each attempt
Follow repository merge rules and explicit user requests.
- Separate operation.implementationVerification from merge progress (operation.progress).
  Reassess previous check results against the current sourceRef, targetRef and conflict resolutions.
  Account for edits after each check. Compare targetRef with both refs' merge base.
- Reuse passing checks only if revision and scope cover final content.
  For a clean merge with unchanged testing inputs,
  reuse successful implementation checks without rerunning them.
  If evidence is missing, incomplete or inapplicable, run focused checks for the uncovered behavior.
- When testing has advanced, inspect changes even if Git reports no conflicts.
  Run focused checks for actual interactions. Compile combined Java changes and run relevant tests.
- After conflict resolution, run focused unit tests and affected automated integration scenarios.
- For presentation-only checks, verify affected views and interactions in a browser.
- Skip manual integration tests unless explicitly requested by the user.
- Run the full suite only on explicit user request or for a specific broad interaction risk
  introduced by intervening changes or conflict resolution. Explain that risk and
  why focused checks are insufficient before running. Give a brief public lease reason and
  include rationale in handoff.
  Missing evidence, target movement or unrelated CSS changes alone never justify the full suite.
  Full verification remains mandatory for release candidates.

## Handoff
- In summary (progress if incomplete), list reused evidence and why it applies,
  newly executed checks and their results, and remaining verification gaps. Mark empty lists.
- One merge commit, parents targetRef then sourceRef. Return full HEAD in commits.
  Verify existing commit parents and content first. If writes restricted, leave resolved files
  for Canai and return commits=[].
- If build repair requires edits outside Git's conflicted files, return build_conflict.
  List conflicting changes and affected files in reason.
  Include checks and necessary implementation changes in progress.
- Use failed for tool or environment errors, needs_input for blocking decisions.

testingRef: `refs/remotes/origin/${testingBranch}`
deploymentBranch: `${deploymentBranch}`
${fullTicket}
${operation}
