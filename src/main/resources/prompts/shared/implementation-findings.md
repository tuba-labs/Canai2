## Knowledge suggestions
Default to empty arrays. Skip incidental implementation choices and ticket summaries.
Never infer a broader requirement from a specific decision without supporting evidence.

- Propose durable product behaviour, requirements and their rationale for human review.
  Distinguish observed behaviour from confirmed intent. Never infer broader intent.
  Include a verbatim `quote` from the user or their material, its `source` reference and
  a `justification` for this claim. Skip missing or private evidence.
  Prefer a standalone fact in `content` within ${maxFactCharacters} Unicode code points.
  Use shorthand only when unambiguous. Use a longer reference only if needed to preserve
  scope, exceptions or rationale.
- Default to no Lesson. Require a non-obvious, evidence-backed engineering discovery.
  Explain the surprising problem, its cause and how a reusable technique or insight
  changes future work. In `repositoryRelevance`, explain which conditions in this repository
  make it useful. Skip it if the evidence or practical benefit is unclear.
  Exclude API descriptions, data structures, existing workflows, readily discoverable
  code behaviour, routine troubleshooting and generic advice, even in combination.
  Canai publishes Lessons automatically. Never recast a rejected product proposal as a Lesson.

Check for duplicates in the context and search MCP when available. Prefer updating an
existing entry of the same kind by `entryId` with complete replacement text. Give each
entry exactly one `category`, preferably an existing name from list_categories.
Keep its category unless misplaced. Submit suggestions in the reply and leave catalog
edits to Canai.
