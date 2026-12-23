## Purpose

Allow boards to rely on AI verification for tickets with AI tests enabled, reducing duplicate human testing while retaining human control over requirements and release approval.

## Board settings

Add an optional **AI-only testing** setting to Board settings, disabled by default. Keep it independent of the existing AI tests default for new tickets.

Apply AI-only behaviour when both the board setting and the ticket's existing AI tests flag are enabled. Preserve individual ticket selections, including those supplied through templates and investigations. Do not automatically enable AI tests on other tickets.

## Ready for RC

Always rename the **Manual test** board column to **Ready for RC**, regardless of the setting. Update related board labels, tooltips and accessibility text consistently. Preserve the existing internal TEST state, testing iterations, deployment hooks and release membership mechanics.

Continue allowing people to define and edit testable goals during ticket registration.

For AI-only tickets in Ready for RC:

- Display testable goals, AI verdicts and verification evidence as read-only.
- Remove human test result controls, including pass/fail buttons, test response comments, uploads and the form for adding a first goal during testing.
- Remove human approval counters and exclude these tickets from bulk human approval. Preserve statistics and ordinary ticket comments.
- Enforce the restriction on the server, including individual verdict submissions and bulk approval requests.
- Display **Unable to test** as a visible warning and allow the ticket to continue to Ready for RC. Preserve the existing handling of confirmed AI failures.
- Avoid misleading warnings about missing human verification for AI-only tickets. Preserve historical human responses and keep AI evidence separate from human test records.

Tickets without AI tests enabled retain their existing manual testing controls and behaviour. The same applies to all tickets when the board setting is disabled.

## Scope boundaries

Leave the separate release candidate board unchanged, including manual testing, AI regression testing, approval of AI-passed goals and the final human release decision. Preserve existing repository verification requirements and unrelated workflow safeguards.

Follow the repository's UI design skill and verify the board, ticket details and settings in a browser, including mixed ticket selections and board refreshes.

**Open questions**

- How should AI-enabled recovery tickets and Code health reviews without source changes satisfy their existing requirement for a passing human test when AI-only mode disables human verdict entry? These workflows currently depend on human test results for recovery or acceptance.