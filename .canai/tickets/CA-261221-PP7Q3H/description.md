Introduce Micro implementation as a first-class ticket type for small, well-defined cosmetic changes, such as changing a button colour or replacing a decorative icon. Reduce execution time, agent consumption and unnecessary verification while preserving human acceptance and Git safeguards.

## Workflow

The happy path is Ready → Micro implementation → Manual test.

- Add Micro implementation to the existing ticket type selector. Skip design automatically and use the selected implementation engine.
- Perform the change on the normal isolated ticket branch. Check the actual changes and verify the affected appearance and interactions in a browser. Skip automated tests for confirmed cosmetic changes. Record a concise verification summary.
- Complete the merge into the configured testing branch within the implementation phase. Canai should perform the clean merge using its existing Git preparation, verification and publication mechanisms. Avoid a separate merge stage and merge agent invocation on the happy path.
- Enter Manual test only after successful verified publication. Preserve the existing manual testing hook, tested revision, feedback, correction, revert, dependency and release behaviour.

## Prompt management

Introduce exactly one new editable prompt named `micro-implementation.md`, with a concise purpose-specific response contract. Support bundled defaults, app and board overrides, placeholder help and upgrade reviews through the existing prompt editor. Reuse shared instructions and the same Micro prompt for ordinary retries and interview resumes.

Keep standard implementation prompts independent. Avoid checkbox-driven prompt variants and additional Micro-specific merge or resume templates.

## Scope and recovery

Assess eligibility against the actual change. Escalate behavioural changes, uncertain impact and substantial rework to standard implementation on the same ticket. Align repository verification guidance with the narrow cosmetic exception.

Reuse the existing merge workflow when conflicts or intervening testing changes require additional assessment. Preserve publication locking, revision checks, durable checkpoints and recovery after interruption. Never bypass Git verification or publish directly to deployment.

Keep full release-candidate verification unchanged.

## Open design decision

Determine whether Micro should produce public development reports and propose Product knowledge or Lessons. The current implementation response contract requires these fields. Keep the Micro contract consistent with the chosen responsibilities and the goal of reducing execution overhead.