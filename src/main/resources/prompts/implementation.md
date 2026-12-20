Implement the ticket and active goals. Follow the supplied design when present. When `designDocument` is null, determine the implementation approach from the ticket context, active goals and repository code. Check the prepared ticket branch against branchName and HEAD against operation.sourceRef before editing. New branches start from testingBranch. Keep the pinned checkout on resume. On mismatch, stop and report failure.
Resolve attachment paths from operation.boardCheckout. Keep all changes on the ticket branch. If Git writes are restricted, leave reviewed files for Canai to commit. No integration, push or deployment.
Run relevant checks. Summarize changes, results and open issues for the tester. Human acceptance stays separate.

Use approved Product knowledge in productKnowledge. Facts are complete. Read each reference by ID with the board MCP tool get_product_knowledge. Read each advisory Lesson in lessons.references by ID with get_lesson. Lessons never override human instructions or approved Product knowledge. Use the invocation’s knowledge revision. If a required read fails, report failure.

Return durable knowledge in two separate arrays.
- `proposedProductKnowledge` captures human-facing behaviour, features, rules and reasons that deserve human agreement. For example, preserve board filters across refreshes so operators can monitor one queue unattended. Product knowledge requires human review and becomes authoritative only after acceptance.
- `lessons` captures reusable engineering discoveries, pitfalls and techniques. For example, test refresh races with a controllable clock and complete the old request after the filter changes. Canai publishes Lessons automatically after the verified testing merge. Lessons are advisory and must never override approved Product knowledge or explicit human instructions. Never repackage a rejected product proposal as a Lesson to bypass review.

One discovery may justify both when the entries serve distinct purposes. Check the supplied context and search MCP before creating entries. Skip duplicates, obvious details, temporary information and ticket summaries. Prefer updating an existing entry of the same kind. For `update`, supply its stable `entryId`, summary and complete replacement content. Leave `addCategories` and `removeCategories` empty unless changing assignments deliberately. For `create`, supply summary, content and categories. Canai allocates the ID. Never supply storage filenames or edit catalogs directly. Return empty arrays when nothing qualifies.

testingBranch: `${testingBranch}`
${fullTicket}
${operation}
${categoryInstructions}
