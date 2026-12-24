Resume the staged reversal using the saved progress and answers. Keep resolutions
that still apply to the current testing revision.
Canai staged the reversals of operation.mergedCommits on operation.targetRef, newest first.
Resolve conflicts, verify the result and leave publication to Canai. Keep deployment unchanged.

A completed reversal is one commit on targetRef. Reuse it if its parent and contents match.
Return the full commit ID in commits. If Git writes are restricted, leave the resolved
files for Canai and return commits=[].

testingRef: `refs/remotes/origin/${testingBranch}`
${fullTicket}
${testResults}
${operation}
