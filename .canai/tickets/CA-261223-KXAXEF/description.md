## Problem

Investigation drafts currently express dependencies through `dependsOn`, which accepts only earlier proposal numbers. Single-ticket creation explicitly requires an empty array. Consequently, a user can request a dependency on an existing board ticket and have that request appear in the description without establishing a scheduling dependency.

The full ticket editor already supports existing ticket IDs. Extend investigation drafting, review and registration to carry those dependencies directly.

## Required behaviour

- Support existing-ticket dependencies in reviewed single-ticket drafts, reviewed breakdowns and automatic ticket creation.
- Include an existing ticket as a prerequisite only when the user explicitly requests that dependency. Do not suggest or add dependencies merely because tickets appear related, are mentioned in the discussion or are discovered through MCP.
- Continue identifying necessary dependencies between newly generated tickets during batch creation. Preserve the existing `dependsOn` semantics for direct, earlier proposal numbers, including references across batches within the same order.
- Allow a proposal to depend on both existing board tickets and earlier proposals.
- Represent existing-ticket dependencies separately using full ticket IDs, for example through a `dependsOnTicketIds` array. An empty numeric `dependsOn` array in single-ticket mode must still allow existing-ticket dependencies.

## Reviewed creation

Show explicitly requested existing prerequisites preselected in the proposal review. Allow the user to inspect, remove or correct them before registration. Preserve selections when opening the full ticket editor and when returning to review. Register the reviewed dependencies regardless of which creation path the user chooses.

## Automatic creation

Include explicitly requested existing prerequisites in the plan presented for approval. Carry the approved assignments through automatic batch generation, submission, registration and recovery. Prevent automatic creation from introducing existing-ticket dependencies outside the approved plan. Retain the existing single plan approval workflow.

## Contracts and persistence

Update the investigation conversion instructions, structured reply contracts, examples, validation, automatic creation prompts and MCP batch submission contract consistently. Preserve compatibility with previously saved proposals, reviews and interrupted orders that lack the new field. Include appropriate prompt upgrade guidance for existing overrides.

Reuse the existing ticket dependency validation, persistence and scheduling mechanisms. Validate targets against the current board and reject invalid, missing, duplicate, self-referencing or circular dependencies with actionable feedback. Never silently discard a requested dependency or substitute descriptive prose for a scheduling link.

Preserve registration safety across retries, partial batches and restarts. An incomplete dependency assignment must never make a ticket runnable.

## Verification

Cover prompt rendering, reply validation, reviewed creation, automatic batch submission, registration, recovery and scheduling using offline fixtures. Verify dependency selection and editing in the browser.