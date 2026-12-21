## Problem

Repositories can instruct agents to maintain product requirements in separate Markdown design documents while CanAI also supplies approved Product knowledge. These sources can diverge, leaving agents with inconsistent requirements.

Give board owners a recurring compatibility check, three explicit resolution options and a central place to inspect and run board maintenance jobs.

## Repository instruction compatibility

Add a board-level **Competing sources of truth** warning in Problems. Whenever Knowledge is enabled, warn if `AGENTS.md` is absent or lacks a clear instruction directing agents to maintain product requirements in CanAI Knowledge instead of separate design documents.

Assess the meaning of the instructions through structured AI review. A reference to CanAI Knowledge alone is insufficient. The warning must work even when no design documents or overlapping Knowledge entries exist yet.

Show the affected repository files, relevant instruction excerpts, conflicting directions and examples of overlapping approved Knowledge where available. Explain the risk and distinguish product requirements from technical instructions and ordinary explanatory documentation.

The check is always scheduled while Knowledge is enabled, without a separate opt-in. Use the existing **Background status checks** interval. Run independently of problem notification subscriptions, since the existing `BoardProblemAlerts` scan skips boards without subscribers.

Reuse previous results when relevant repository content, Knowledge and review inputs are unchanged. Unrelated commits must not consume additional AI allowance. Manual execution requests fresh analysis. Prevent concurrent executions of the same job on a board across scheduled and manual triggers.

The compatibility check reports findings without automatically modifying repository files, changing Knowledge or pausing ticket processing. Distinguish an unsuccessful inspection from a successful compatibility assessment.

## Resolution options

Present all three resolutions from the warning.

### 1. Update AGENTS.md

Create or update the repository instructions to direct future product knowledge into CanAI. Preserve existing documents and clarify their authority so agents understand how to use them without maintaining competing requirements.

### 2. Migrate to CanAI Knowledge

Provide a migration preview covering the existing design documents and their individual sections. Identify product requirements suitable for reviewed Knowledge entries, existing equivalent entries, conflicting requirements, technical guidance to retain and content needing human judgment.

Handle mixed-purpose documents such as a shop design document containing both purchasing requirements and technical implementation instructions. Preserve technical content in the repository. Allow the reviewer to inspect and approve the proposed Knowledge changes before removing the corresponding source material.

Update `AGENTS.md`, remove only successfully migrated and explicitly approved documentation, and repair references to removed or relocated content. Preserve unmigrated content and avoid duplicating existing Knowledge. Reuse the existing reviewed Knowledge and Deep Dream capabilities where appropriate.

### Repository change review for options 1 and 2

Provide an integrated review showing the exact proposed repository changes, including additions, edits, deletions and reference repairs. Require explicit confirmation before publishing to the configured testing branch. Follow the existing repository skill review and confirmation pattern.

Invalidate the preview when the reviewed repository revision or relevant Knowledge changes. Require a fresh review before publication. Cancellation must leave unapproved changes unapplied. A failed migration must not remove requirements that have not been successfully preserved in approved Knowledge.

Reassess the resulting instructions on subsequent compatibility checks. An inadequate correction must produce the warning again without a permanent dismissal or suppression.

### 3. Disable Knowledge

Add a persistent, reversible board-wide Knowledge setting. Repository documentation remains authoritative when Knowledge is disabled. Preserve existing board behaviour for boards that have not disabled Knowledge.

While disabled, suppress Product knowledge and Lessons in agent context, Knowledge lookups through MCP, Knowledge generation, proposals, automatic Lesson publication and all Dreaming modes, including scheduled, on-demand and Deep Dream discovery. Enforce the setting across prompt rendering, custom template variables and legacy aliases, investigations, execution and publication paths, and server-side actions.

**Keep category-specific AI instructions operational.** Preserve ticket categorization and repository skills. Keep existing Knowledge, Lessons and review history available for inspection and subsequent reactivation without deleting records. Suppress the competing-sources warning and its AI analysis while Knowledge is disabled.

Disabling the Dreaming schedule alone must remain distinct from disabling Knowledge.

## Board Settings → Jobs

Consolidate manual execution controls into a Jobs tab using the existing settings design conventions. Include all six jobs.

| Job | Behaviour |
|---|---|
| Repository instruction compatibility | Use Background status checks whenever Knowledge is enabled. Identify AI allowance usage. |
| Git branch access | Check the configured branches without starting ticket work. Preserve existing readiness checks and retry behaviour. |
| MCP configuration | Inspect the saved repository configuration without installing or modifying it. |
| Ticket and knowledge integrity | Check board data and applicable Knowledge references and expose findings through Problems. |
| Manual test hook coverage | Reassess existing deployment evidence without executing stage hooks. |
| Dreaming | Retain the existing idle schedule and on-demand review behaviour while Knowledge is enabled. Identify AI allowance usage. |

For each job show its effective schedule or execution conditions, last execution, current status, last result, execution history, a link to the relevant results and a **Run now** action. Clearly indicate jobs consuming AI allowance before execution. Distinguish disabled, running, failed, warning, successful and previously unexecuted jobs. Identify reused results without implying that fresh AI analysis occurred.

Manual execution bypasses cached results and must not duplicate an active run or incur duplicate agent charges. Existing configuration and result views should remain accessible from the consolidated controls. Preserve the independent timing of workflow decisions, ticket publication, hook execution and Dreaming.

## Verification

Cover the compatibility assessment, scheduling, cache invalidation, concurrent triggers, reviewed publication, migration safety and Knowledge setting with deterministic automated scenarios using fixture agents and repositories. Verify Jobs, Problems, settings, review previews and confirmation flows in a browser. Exercise the affected prompt and workflow paths with Knowledge enabled and disabled.