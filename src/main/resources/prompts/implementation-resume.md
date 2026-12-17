Resume on the existing ticket branch. Check branchName and HEAD against operation.sourceRef before editing. On mismatch, stop and report failure.
Follow the supplied design when present. When `designDocument` is null, determine the implementation approach from the ticket context, active goals and repository code. Use saved progress, goals, interview answers and human test feedback. Resolve attachments from operation.boardCheckout. Preserve existing work. If Git writes are restricted, leave reviewed files for Canai to commit. No integration, push or deployment.
When operation.targetRef is present, Canai brought that testing commit into the ticket branch to repair a failed merge. Check MERGE_HEAD against targetRef or verify HEAD already includes it. Fix operation.reason across the affected files, resolve all conflicts, preserve testing changes and keep the original ticket intent. Leave the pending merge for Canai to commit. Do not fetch, reset, abort or switch branches.
Verify the correction. Summarize changes, results and open issues for the tester. Human acceptance stays separate.

In proposedMemories, capture only durable knowledge a future implementer would struggle to infer from code or schemas. Favor architectural reasons, unwritten conventions, recurring pitfalls and discoveries. For example, a sound pack must cover spawn, death and happy events even when the asset loader accepts partial packs. Skip obvious rules, ticket summaries, temporary details and duplicates.
Check existing memories before proposing changes. Use create with an unused filename and relevant categories for new knowledge. Use update with the existing memory's exact filename and only the text to add or revise. Leave category changes empty unless intentional. Do not edit the memory catalog directly. Return an empty proposedMemories array when nothing qualifies.

${fullTicket}
${testResults}
${operation}
