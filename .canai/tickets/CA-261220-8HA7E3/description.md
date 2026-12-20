Ensure every implementation ticket is considered for automatic categorization before the AI starts working on it, including tickets created without AI rewriting.

Categories determine which Product knowledge, Lessons and category-specific instructions are included in work prompts. The investigation found that 48 of 106 tickets had no categories, while 56 of the 58 categorized tickets used the broad `workflow` category. Improve the relevance of supplied context without unnecessarily increasing prompt size or execution cost.

## Expected behaviour

- Before design, ask a lightweight AI model to select relevant existing board categories using only the ticket title, description, active testable goals and available category names.
- Before implementation, reconsider categorization when the design, interview answers or changed ticket text provide additional information. Avoid repeating classification against unchanged inputs.
- When design is skipped, perform the initial classification before implementation.
- Automatically persist clear matches before rendering the corresponding work prompt. Preserve existing category selections and avoid duplicate associations.
- Require consideration of categories, while allowing an empty result when no category is suitable. Never invent or create categories during classification.
- Keep classification independent of repository contents, attachments, Product knowledge, Lessons and category instructions. The classifier should determine which context is relevant without first consuming that context.
- Skip classification when the board has no categories. An unavailable classifier, invalid response or timeout must leave existing selections intact and allow normal ticket processing to continue.
- Add engine selection in app and board the same way other engine choices are

## Integration constraints

Use the existing board prompt infrastructure and a dedicated structured response contract restricted to the category catalog supplied for that invocation. The existing category-check prompt matches proposed category names against the catalog and has a different responsibility.

Persist category associations through the existing ticket category service and ownership boundaries. Record classification exchanges separately from design and implementation attempts so they cannot interfere with readiness, retries, recovery or saved work replies. Preserve existing prompt overrides and manual category management.

Keep the existing ticket rewriting and investigation conversion behaviour. Exclude automatic catalog cleanup, historical ticket backfilling and mandatory human categorization.

## Design questions

Determine how to select an inexpensive classification engine using the available harness configuration. Consider whether optional one-sentence category descriptions would improve classification of ambiguous names, while keeping the initial classifier usable with the existing name-only catalog.