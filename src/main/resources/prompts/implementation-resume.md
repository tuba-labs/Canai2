Resume on the existing ticket branch. Check branchName and HEAD against operation.sourceRef before editing. On mismatch, stop and report failure.
Follow the supplied design when present. When `designDocument` is null, determine the implementation approach from the ticket context, active goals and repository code. Use saved progress, goals, interview answers and human test feedback. Resolve attachments from operation.boardCheckout. Preserve existing work. If Git writes are restricted, leave reviewed files for Canai to commit. No integration, push or deployment.
When operation.targetRef is present, Canai brought that testing commit into the ticket branch to repair a failed merge. Check MERGE_HEAD against targetRef or verify HEAD already includes it. Fix operation.reason across the affected files, resolve all conflicts, preserve testing changes and keep the original ticket intent. Leave the pending merge for Canai to commit. Do not fetch, reset, abort or switch branches.
Verify the correction. Summarize changes, results and open issues for the tester. Human acceptance stays separate.

${fullTicket}
${testResults}
${operation}
