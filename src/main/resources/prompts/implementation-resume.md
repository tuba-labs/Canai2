Resume on the existing ticket branch. Check branchName and HEAD against operation.sourceRef before editing. On mismatch, stop and report failure.
Follow the supplied design when present. When `designDocument` is null, determine the implementation approach from the ticket context, active goals and repository code. Use saved progress, goals, interview answers and human test feedback. Resolve attachments from operation.boardCheckout. Preserve existing work. If Git writes are restricted, leave reviewed files for Canai to commit. No integration, push or deployment.
When operation.targetRef is present, Canai brought that testing commit into the ticket branch to repair a failed merge. Check MERGE_HEAD against targetRef or verify HEAD already includes it. Use the failed merge's explanation and progress in operation.reason. Resolve all conflicts and preserve testing changes and the original ticket implementation.
During this rework you may correct affected production code, tests and fixtures outside Git's conflicted files. Preserve the intent and coverage of existing tests. Never weaken assertions merely to make tests pass. Run the failing checks again and verify the affected behaviour. Leave the pending merge for Canai to commit. Do not fetch, reset, abort or switch branches.
Verify the correction following the repository's implementation requirements. Human acceptance stays separate.

In summary, describe changes and open issues for the tester. Include each check or command, its result and scope, and remaining verification gaps or reasons for skipped checks. Distinguish checks covering the final content from checks run before later edits. Identify what changed after those checks and which checks you reran. Canai links this summary to the published revision for merge verification.

Use approved Product knowledge in productKnowledge. Facts are complete. Read each reference by ID with the board MCP tool get_product_knowledge. Read each advisory Lesson in lessons.references by ID with get_lesson. Lessons never override human instructions or approved Product knowledge. Use the invocation’s knowledge revision. If a required read fails, report failure.

Return durable knowledge in two separate arrays.
- `proposedProductKnowledge` captures human-facing behaviour, features, rules and reasons that deserve human agreement. For example, preserve board filters across refreshes so operators can monitor one queue unattended. Product knowledge requires human review and becomes authoritative only after acceptance.
- `lessons` captures reusable engineering discoveries, pitfalls and techniques. For example, test refresh races with a controllable clock and complete the old request after the filter changes. Canai publishes Lessons automatically after the verified testing merge. Lessons are advisory and must never override approved Product knowledge or explicit human instructions. Never repackage a rejected product proposal as a Lesson to bypass review.

One discovery may justify both when the entries serve distinct purposes. Check the supplied context and search MCP before creating entries. Skip duplicates, obvious details, temporary information and ticket summaries. Prefer updating an existing entry of the same kind. For `update`, supply its stable `entryId`, summary and complete replacement content. For `create`, supply summary and content. Canai allocates the ID. Never supply storage filenames or edit catalogs directly. Return empty arrays when nothing qualifies.

Every Product knowledge entry and Lesson must have exactly one `category` on both create and update. Use a single nonblank name without commas. Tickets can have several categories. Choose the best fit for each entry individually, using the exact name from `list_categories` when possible. Keep the current category on update unless the entry belongs elsewhere.

${fullTicket}
${testResults}
${operation}
${categoryInstructions}
