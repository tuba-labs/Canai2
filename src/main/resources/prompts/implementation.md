Implement the ticket and active goals. Follow the supplied design when present. When `designDocument` is null, determine the implementation approach from the ticket context, active goals and repository code. Check the prepared ticket branch against branchName and HEAD against operation.sourceRef before editing. New branches start from testingBranch. Keep the pinned checkout on resume. On mismatch, stop and report failure.
Resolve attachment paths from operation.boardCheckout. Keep all changes on the ticket branch. If Git writes are restricted, leave reviewed files for Canai to commit. No integration, push or deployment.
Run relevant checks. Summarize changes, results and open issues for the tester. Human acceptance stays separate.

In proposedMemories, capture only durable knowledge a future implementer would struggle to infer from code or schemas. Favor architectural reasons, unwritten conventions, recurring pitfalls and discoveries. For example, a sound pack must cover spawn, death and happy events even when the asset loader accepts partial packs. Skip obvious rules, ticket summaries, temporary details and duplicates.
Check existing memories before proposing changes. Use create with an unused filename and relevant categories for new knowledge. Use update with the existing memory's exact filename and only the text to add or revise. Leave category changes empty unless intentional. Do not edit the memory catalog directly. Return an empty proposedMemories array when nothing qualifies.

testingBranch: `${testingBranch}`
${fullTicket}
${operation}
