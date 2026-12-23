## Approach

Extend the existing investigation workflow at `549b7d78224e`. Keep repository access read-only throughout.

### Board information and suggestions

- Register paginated board queries through `BoardToolSet`. Reuse `BoardTicketManager.display`, `DependencyGate.display`, worker ownership, ticket progress and existing Problems sources. Report priority, readiness, direct dependencies, verified blockers, worker queues and resource waits separately. Add an observational lease-position lookup through `AgentResources` because the current lookup can advance scheduling. Exclude private records, sensitive diagnostics and inaccessible references.
- Give eligible investigation turns MCP tools to stage ticket drafts, breakdowns, knowledge suggestions and plans. Persist validated proposals with their completed exchange, without changing board records. Deduplicate submissions by stable proposal identity.
- Route **Create tickets** through the same tools. Preserve optional interviews, explicit skips, Draft now, templates, attachments, independent ticket categories, editing and registration options. Explicit registration approves the reviewed selection and prerequisites. Keep Product knowledge and Lesson decisions human-controlled, including overwrite revision checks. Respect disabled Knowledge.
- Replace live `saveRequest` and dedicated ticket proposal reply contracts, prompts and preview handling. Adapt historical replies, decisions and receipts into the shared presentation. Restore ordinary chat instructions after interviews and drafting forks. Retain browser-only actions.

### Approval and execution

Store versioned plans and independent decision and operation records alongside the investigation. Show the objective, allowed operations and values, target IDs or validated selection criteria, cumulative limits, registration settings and consequences. Resolve criteria to a reviewable candidate set. Provide **Approve**, **Reject** and **Request changes**. Bind approval to the exact revision through a session-validated POST. Changes require fresh approval.

Extend `CreationWorker`, `CreationSession`, `CreationLedger` and `BoardMcpAccess.Scope`. Only an approved worker receives a short-lived execution capability bound to its board, investigation, plan revision and attempt. Check discovery and every invocation against that capability. Ordinary chat, independent clients, private conversations and YOLO investigations receive no new mutation rights.

Serialize reservations against the plan's remaining limits across calls and batches, including prerequisites. Let the AI choose eligible tickets and values within scope. Revalidate scope, lifecycle, core and child revisions under existing dependency and ticket locks. Reuse priority actions, editor validation, dependency cycle checks and promotion publication. Automatic Mark ready defaults off. Preserve separate maintenance, YOLO, testing, release and Needs input approvals.

### Recovery and presentation

Record stable operation IDs and immutable inputs before execution. Journal edit receipts with ticket changes and reuse registration origins and batch receipts. Reconcile interrupted operations before explicit resume, returning recorded results for duplicates and pausing ambiguous outcomes. Stop revokes further admission and preserves completed work.

Extend the investigation view and existing progress controls with compact plan details, live counts and linked successful, skipped and failed outcomes. Preserve unsaved review edits across refreshes. Recover uncertain submissions through authoritative reads without replaying writes.

## Verification

Run ` .\mvnw.cmd verify` covering MCP discovery and authorization, read-only observations, concurrent limits, stale edits, invalid dependencies, interrupted publication, duplicate delivery and legacy history. Exercise a ten-ticket reprioritization across multiple calls and reject an eleventh. Browser-check approval, rejection, revision requests, progress, Stop, recovery, retained shortcuts and knowledge decisions.

Design only. No source changes or tests executed.