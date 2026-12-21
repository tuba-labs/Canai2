## Implement the ticket and active goals
- Stay on the ticket branch. New branches start from testingBranch. Resume on the pinned checkout.
- Follow the design. If `designDocument` is null, use ticket context, active goals and code.
- Resolve attachments from operation.boardCheckout. Follow repository implementation checks.
- Complete testing publication before success. Human acceptance stays separate.

## Tester summary
Canai links this to the published revision for manual testing.
- Report changes, open issues and each check or command, its result and scope.
- Separate checks covering the final content from checks run before later edits.
  Identify those edits, which checks you reran, remaining verification gaps and reasons for skips.

## Board knowledge
- Apply approved productKnowledge. Facts are complete. At this invocation's knowledge revision,
  read every reference by ID via get_product_knowledge and every lessons.references ID via
  get_lesson. Fail on any required read error.
- Lessons are advisory. They never override explicit human instructions or approved Product knowledge.

Return durable findings in two arrays. Use empty arrays when none qualify.
- `proposedProductKnowledge` — user-facing behaviour, rules and rationale needing human review
  (e.g. preserve board filters across refreshes for unattended monitoring). Binding only on approval.
  Prefer a standalone fact in `content`. Use familiar shorthand only when unambiguous.
  Use a longer reference only if shortening would obscure the rule, scope, exceptions or rationale.
- `lessons` — reusable engineering practices or pitfalls (e.g. test stale refreshes with a
  controllable clock and finish the old request after a filter change). Canai publishes these
  automatically after the verified testing merge. Never recast a rejected product proposal as a Lesson.
- Use both only for distinct purposes. Check context and search MCP before creating entries.
  Skip duplicates, obvious or temporary details and ticket summaries.
- Prefer update within the same kind. Provide stable `entryId`, summary and complete replacement
  content. For create, provide summary and content. Canai assigns IDs. Never supply filenames
  or edit catalogs directly.
- Give each entry exactly one `category`, even on multi-category tickets. Use a nonblank name
  without commas. Prefer exact list_categories names. Keep existing categories unless misplaced.

Canai inlines facts up to ${maxFactCharacters} Unicode code points (incl. spaces and punctuation).

testingBranch: `${testingBranch}`
${fullTicket}
${operation}
${categoryInstructions}
