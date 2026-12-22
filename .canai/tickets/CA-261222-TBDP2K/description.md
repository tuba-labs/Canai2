## Purpose

Help board owners understand which Product knowledge and Lessons contribute to AI work, how frequently they are supplied and whether changes improve their usefulness. Frequently supplied general information can accumulate high usage counts even when it adds little value. Show generality independently so users can interpret the statistics themselves.

## Supply and usage tracking

Limit collection to Design, Implementation, Implementation Resume and Micro implementation.

- Automatically record which Product knowledge and Lesson entries Canai actually supplies in each agent invocation, including inline facts and references. Respect the rendered template, category selection, direct links and existing workflow-specific knowledge selection.
- Extend the structured responses and associated prompt instructions to report the stable IDs of entries the agent actually used. Allow an empty list. Agents should omit merely relevant entries and should not assign importance ratings or explain their usage.
- Distinguish information supplied in the prompt from information independently discovered through MCP search. Mandatory reference reads alone do not establish usefulness.
- Associate observations with the board, ticket, prompt exchange, workflow, engine, timestamp and entry version used by that invocation. Prevent duplicate counting when recovering or replaying an exchange.
- Preserve compatibility with existing saved prompts and replies. Missing usage reports represent unknown usage. Statistics collection must not introduce unnecessary workflow failures or change knowledge publication behaviour.

The existing implementation knowledge revision index includes entries available through search. Use the actual rendered selection when determining supply counts and the pinned knowledge snapshot when resolving historical versions.

## Version history

Maintain independent statistics and generality ratings for each content version of an entry. Start a fresh version only when the content or summary changes. Preserve accumulated statistics and ratings across title, filename, category and other metadata-only changes.

Retain previous versions and their statistics for comparison. An invocation that finishes after an entry has been edited must remain associated with the version it received. Reuse existing stable entry identities and immutable knowledge snapshots where appropriate. Existing storage revisions can change on metadata edits, so account for the distinction when identifying statistical versions.

## Generality assessment

Extend ordinary Dreaming reviews to assess the generality of Product knowledge and Lessons independently of their usage frequency. Assess how readily a competent AI could infer the information from general knowledge, repository instructions, source code and tests. Distinguish obvious information from specialized product rules, exceptions and rationale that are difficult to discover independently.

Use the existing Dreaming review process, including its scheduling and knowledge settings. New and changed content versions remain visibly unrated until assessed. Preserve historical ratings with their corresponding versions. Do not supply aggregated popularity statistics to influence the assessment.

## Statistics and comparison

Make statistics accessible from the board's Product knowledge and Lessons views. Show the current version's supply count, reported usage count, usage percentage, distinct ticket count, last reported usage and generality rating. Allow users to inspect usage history and compare current and previous versions, including the corresponding content and summary.

Calculate the usage percentage from supplied entries with valid usage reports. Distinguish missing evidence from confirmed zero usage. Label usage as AI-reported so users understand the limitations of self-assessment.

Display generality and raw statistics separately. Do not calculate weighted scores, automatically retire entries, change their authority or alter knowledge selection based on these measurements. Exclude other workflows and experimental AI reruns from this ticket.

## Open questions

- Which scale should Dreaming use for generality? The discussed example ranges from 1 for obvious information to 5 for specialized information that is difficult to infer.
- Should Dreaming retain a short explanation alongside each generality rating?
- Should independently discovered entries have a separate usage count in the statistics view, or only be identified in usage history?