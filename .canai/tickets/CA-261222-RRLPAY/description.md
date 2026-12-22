## Purpose

Make Dreaming useful for large, inconsistent applications, including repositories developed independently of Canai. Users need to understand exactly what they are approving, organize discoveries into meaningful categories and correct misleading findings before they become knowledge.

The current flat review list makes related suggestions difficult to assess together. Discovery also has a hard limit of 24 findings, and regular Dreaming lacks persistent file-level coverage tracking.

## Category-based review

Replace the flat list of pending findings with a compact, one-at-a-time review experience consistent with the existing Product knowledge proposal editor.

Provide a category dropdown showing outstanding finding counts, previous and next navigation, progress within the selected category and overall remaining work. Allow users to switch categories without deciding every preceding finding.

For a proposed category, show its name, purpose and a preview of the dependent findings grouped by type. Offer these actions before individual acceptance becomes available.

- **Create** accepts the category name and leaves its findings pending.
- **Rename** creates the category under a chosen name and carries its pending findings along.
- **Merge into** assigns the pending findings to another existing or proposed category. Preserve existing knowledge and instructions and surface conflicts for explicit resolution.
- **Reject all** rejects the proposed category and its remaining dependent findings after confirmation showing the affected count.

Existing categories proceed directly to individual review. Allow rejection of all remaining suggestions in an existing category for the current run without removing the category, previously accepted knowledge or unrelated findings.

## Individual finding review

Make the exact text that will be saved prominent and directly editable. Show the finding type, destination category and effect of acceptance. Keep supporting evidence and reasoning readily accessible but visually separate from the proposed knowledge. Clearly identify conflicting behaviour and uncertainty.

Offer **Accept**, **Rewrite**, **Move** and **Reject** for applicable findings.

- Accept saves the displayed result and advances to the next outstanding finding.
- Rewrite provides an AI-generated alternative for inspection and further editing. Applying a rewrite to the editor does not approve it.
- Move changes the destination category while keeping the finding pending.
- Reject records the decision and advances.

Retain individual human approval for Deep Dream findings. Preserve existing safeguards for removals, consolidations, possible regressions, stale proposals, automatic approvals and separate consent for publication. Keep Start investigation available without resolving the finding. Preserve direct links from investigations and the Development log, including links to decided findings.

Keep completed decisions, original proposals, evidence and accepted wording accessible in history. Preserve progress when returning to a partially reviewed run. Follow the existing settings design and support narrow screens.

## Repository-driven discovery

Remove the hard limit of 24 findings from Deep Dream, scheduled Dreaming and on-demand Dreaming. Update the response contracts and validation while retaining compatibility with previously recorded exchanges. Bound the material examined during regular reviews instead of imposing a numerical quota on useful findings.

Deep Dream must discover all selected types of knowledge across the eligible repository in one user-initiated discovery experience. Collect categories and their dependent findings together. Do not require an intermediate category approval or a second user-initiated discovery. If the work requires multiple agent invocations, continue automatically and consolidate the results for review. Explain the potential agent allowance consumption.

Use discovery-specific prompt instructions where necessary. Preserve the setup wizard's discovery choices and provide an explicit **Review all files** action for existing boards so users can deliberately repeat comprehensive discovery, including previously examined files.

Regular Dreaming must independently consider the following sources of evidence.

- New and changed files on the configured testing branch, regardless of whether the changes originated from Canai tickets.
- Eligible repository files that have never been examined, selected in bounded, repeatable batches without replacement.
- Existing Product knowledge and Lessons requiring verification.
- Completed tickets, including human decisions, corrections and reusable engineering experience.

Maintain persistent file-level coverage per board so regular reviews progressively examine the entire eligible repository, including code that predates the board. Prioritize changes while ensuring previously unexamined areas continue to receive coverage. Ticket activity must not be a prerequisite for repository discovery.

Automatically examine each eligible file version only once. After completing coverage, never start another automatic rotation of unchanged files. New or changed files become eligible again. Explicit full discovery remains available independently. Keep knowledge verification and ticket processing independent from file coverage.

Record progress only after validated results have been safely recorded, including successful examinations yielding no findings. Resume interrupted or incomplete work without skipping material or duplicating proposals. Preserve pinned testing revisions, existing scheduling controls, read-only execution, duplicate-run protection and recovery behaviour.

## Exclude repository agent instructions

Completely exclude AGENTS.md from Dreaming, including nested instruction files and automatic loading into the agent context. Exclude applicable AGENTS override files as well. Dreaming must neither consult these instructions for duplicate detection nor derive findings or citations from them.

Enforce the exclusion through the execution environment, evidence selection and validation. A prompt instruction alone is insufficient. Preserve access to eligible repository evidence and approved board knowledge. Leave unrelated coding workflows and the repository instruction compatibility checker unchanged.

## Plain-language findings

Instruct Dreaming to write general Product knowledge, category descriptions and reviewer-facing explanations for someone who understands the application but has never read its source code.

Use familiar application terminology. Explain what users can do, what happens and which exceptions apply. Keep incidental implementation details, class names and technical references in the supporting evidence. Technical terminology remains appropriate for genuinely technical subjects, engineering Lessons and category instructions.

Clearly distinguish observed behaviour from confirmed product requirements. When different parts of the application behave inconsistently, describe the disagreement in understandable language and avoid inventing the intended rule.

## Verification

Use deterministic repository and agent fixtures to exercise comprehensive discovery, incremental coverage, large result sets, instruction exclusion and recovery. Verify the rendered review workflow in a browser, including category decisions, editing, navigation, history and investigation links. Preserve existing approval and publication protections.