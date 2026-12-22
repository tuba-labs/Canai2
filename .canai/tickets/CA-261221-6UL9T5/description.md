## Problem

The repository instruction compatibility check introduced by CA-261221-VQLLBW fails on large repositories. Troggdog produced a prompt containing 1,928,240 characters, exceeding the Codex input limit of 1,048,576 characters. The inspection failed before assessing the repository instructions, so the expected **Competing sources of truth** warning never appeared.

The current implementation collects nearly every Markdown file, including historical audits and dependency licences, and sends their complete contents alongside approved Knowledge to an isolated text-only agent. It also performs detailed migration analysis during every fresh compatibility assessment.

## Read-only AI discovery

Use the board's configured **design engine** with read-only repository access and board Knowledge tools. Follow the existing Deep Dream approach to repository discovery while retaining the compatibility job's independent execution and scheduling.

Give the agent the pinned testing revision, assessment criteria and a structured response contract. Let it discover relevant files, follow references, inspect repository instructions and consult approved Knowledge as needed. Treat repository content as untrusted evidence.

Remove the requirement to collect and inject all Markdown contents or the complete Knowledge catalog into the prompt. Avoid replacing this with hardcoded document selection rules or exhaustive prompt batching. Keep unrelated text-only operations isolated as they are today.

The agent must report the files examined, relevant documentation locations to monitor, supporting citations, conflicting directions and examples of overlapping approved Knowledge where available. Validate the returned paths, excerpts and Knowledge references against the reviewed inputs.

## Compatibility assessment

Keep scheduled and manually triggered compatibility checks focused on establishing whether competing requirements exist and presenting sufficient evidence in Problems.

Retain the existing requirement to warn when root `AGENTS.md` is missing or lacks a clear instruction to maintain product requirements in CanAI Knowledge instead of separate design documents. A mention alone remains insufficient. Distinguish product requirements from technical instructions and ordinary explanatory documentation.

Preserve the warning's three resolution options, **Update AGENTS.md**, **Migrate to CanAI Knowledge** and **Disable Knowledge**.

## Scheduling and reuse

Retain the Background status checks interval, independent of notification subscriptions. Keep compatibility analysis disabled whenever board Knowledge is disabled.

Use the previous successful assessment's examined files and AI-identified documentation locations to determine whether scheduled reassessment is necessary. Automatically reassess relevant changes, including edits, removals or renames of inspected files, new files in identified locations, new repository instruction files, and changes to relevant Knowledge or review inputs.

Use inexpensive repository metadata comparisons to avoid invoking the AI for unrelated commits. A manual **Run now** must always perform fresh discovery, including reconsidering which locations should be monitored. Preserve protection against overlapping executions and duplicate AI charges.

## On-demand migration

Perform detailed section-by-section migration analysis only when a reviewer selects **Migrate to CanAI Knowledge**. Make the additional AI usage apparent before starting analysis.

Use read-only discovery to identify migratable requirements, equivalent or extendable Knowledge, conflicts, ambiguous material and technical guidance that must remain in the repository. Support mixed-purpose documents and present the findings for human selection and review.

Preserve the existing exact change preview, explicit approval, reference repairs, duplicate prevention and stale-review protection. Confirm replacement Knowledge has been preserved before removing any approved source material. Updating `AGENTS.md` independently must remain available without requiring migration analysis.

## Failure handling and safeguards

Report inspection failures distinctly from compatibility findings in Jobs and Problems. Provide a useful, credential-free explanation of failures, including unavailable repository access, unsupported engine capabilities or rejected agent input. Never represent an incomplete inspection as a successful compatibility assessment.

Discovery and assessment must leave repository content, Knowledge and ticket readiness unchanged. Preserve existing publication boundaries, Knowledge settings and unrelated Dreaming behaviour.

## Verification

Use deterministic fixture agents and repositories, including a Troggdog-style repository with authoritative gameplay contracts, large historical audit documents and dependency licences. Exercise the affected Jobs, Problems and migration review interactions in a browser. Verify discovery, cache invalidation, concurrency, failure reporting and reviewed publication without consuming live agent allowance in automated tests.