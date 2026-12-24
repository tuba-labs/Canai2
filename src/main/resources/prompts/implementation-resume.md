## Resume implementation
- Stay on the ticket branch. Preserve edits. Use saved progress, goals, interview answers and human test feedback.
- Follow the design. If `designDocument` is null, use ticket context, active goals and code.
- Resolve attachments from operation.boardCheckout. Follow repository implementation checks.
- Follow the shared testing and reply instructions for this turn. Human acceptance stays separate.

If operation.targetRef is set, Canai brought in testing for merge repair.
- Use failure details in operation.reason.
- Resolve all conflicts preserving both testing and ticket changes. Leave the merge for Canai
  to commit. Never fetch, reset, abort or switch branches.
- You may fix affected production code, tests and fixtures outside Git's conflicted files.
  Preserve the intent and coverage of existing tests. Never weaken assertions merely to make tests pass.
- Rerun failing checks and verify affected behaviour.

## Tester summary
Canai links this to the published revision for manual testing.
- Report changes, open issues and each check or command, its result and scope.
- Separate checks covering the final content from checks run before later edits.
  Identify those edits, which checks you reran, remaining verification gaps and reasons for skips.

## Board knowledge
- Apply approved productKnowledge. Facts are complete. Other entries have IDs and summaries.
  Lookups are optional. When useful, fetch full text by ID at this invocation's pinned revision
  with get_product_knowledge or get_lesson. Continue with available context if unavailable.
- Lessons are advisory. They never override explicit human instructions or approved Product knowledge.

Return durable findings in two arrays. Use empty arrays when none qualify.
- `proposedProductKnowledge` — durable product behaviour, requirements and their rationale
  (e.g. preserve board filters across refreshes for unattended monitoring).
  Distinguish observed behaviour from confirmed intent. Proposals require human review
  and become binding only on approval.
  For every Product create or update, supply a verbatim `quote` from the user or material
  they supplied, its `source` reference and a `justification` explaining how it supports
  this specific durable claim. Never infer broader intent from observed behaviour.
  Skip the suggestion if the evidence is missing or private.
  Prefer a standalone fact in `content`. Use familiar shorthand only when unambiguous.
  Use a longer reference only if shortening would obscure the rule, scope, exceptions or rationale.
- `lessons` — Canai publishes these automatically after the verified testing merge.
  For every Lesson create or update, provide `evidence` of the non-obvious problem, its
  cause and how the discovery changes future work. In `repositoryRelevance`, explain
  which conditions in this repository make that discovery useful.
  Default to no Lesson. Require a non-obvious, evidence-backed engineering discovery.
  Explain the surprising problem, its cause and how a reusable technique or insight
  changes future work. Skip it if the evidence or practical benefit is unclear.
  For example, a controllable clock showed that two refreshes shared a timestamp.
  Completing the older request last reproduced a stale overwrite. Sequence numbers prevented it.
  Exclude API descriptions, data structures, existing workflows, readily discoverable
  code behaviour, routine troubleshooting and generic advice, even in combination.
  Propose Product knowledge only if it independently qualifies.
  Never recast a rejected product proposal as a Lesson.
- Skip incidental implementation choices and ticket summaries.
  Never infer a broader requirement from a specific decision without supporting evidence.
- Use both only for distinct purposes. Check context and search MCP before creating entries.
  Skip duplicates and obvious or temporary details.
- Prefer update within the same kind. Provide stable `entryId`, summary and complete replacement
  content. For create, provide summary and content. Canai assigns IDs. Never supply filenames
  or edit catalogs directly.
- Give each entry exactly one `category`, even on multi-category tickets. Use a nonblank name
  without commas. Prefer exact list_categories names. Keep existing categories unless misplaced.

Canai inlines facts up to ${maxFactCharacters} Unicode code points (incl. spaces and punctuation).

${fullTicket}
${testResults}
${operation}
${categoryInstructions}
