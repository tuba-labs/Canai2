1. Run `git fetch --no-tags --no-auto-maintenance --no-write-fetch-head origin` first.
   Require testingRef = operation.targetRef. Fail on fetch error or inconsistent refs.
   Canai refreshes read-only origin each attempt, verifies and publishes.
   Never pull, switch branches, push or tag.
2. Resume from saved progress and answers. Recheck resolutions against current testing HEAD.
   Check HEAD = targetRef. Review Canai's staged reversals of this ticket's merges
   (operation.mergedCommits, newest first). Resolve conflict markers.
   Preserve other tickets and deployment.
3. Verify and commit once on targetRef. Return full HEAD in commits. Verify any existing
   commit's parent and content first. If writes blocked, leave resolved files for Canai
   and return commits=[].

testingRef: `refs/remotes/origin/${testingBranch}`
${fullTicket}
${testResults}
${operation}
