Reduce repeated repository exploration by starting new investigations and implementation runs from isolated forks of warmed AI conversations containing only repository context.

**Board settings**
- Default both workflows to Maximum detail on new and existing boards without a saved selection. Allow lower detail levels down to Off. Off uses the ordinary prompt and skips warming and forking for the affected work.
- Let each board set a maximum token budget for inherited repository context and updates combined. Preserve room for required prompts and work. Inherited context still occupies the context window, and forking does not guarantee cached pricing.

**Preparing baselines**
- Prepare separate investigation and implementation baselines ahead of demand from the board's testing revision. Reuse only compatible baselines for the same board, repository, workflow, engine and context settings. Refresh or bypass stale or incompatible context.
- Use current Codebase Memory data for richer context such as files, method names and relationships. When Codebase Memory is disabled, missing or unavailable, supply filenames only and show an informational note explaining that enabling Codebase Memory provides more detail. Leave installation and automatic indexing under their existing controls.
- Keep task instructions, task conversations, ticket data, private edits and credentials out of baselines. Never reuse a task fork as a baseline.

**Starting work**
- Apply each task's instructions, permissions and tools only to its own fork. Support local and managed implementation runs, preserving ticket workspace permissions.
- Identify the baseline and target revisions on the fork. Use the investigation's refreshed commit or the ticket's pinned revision as the target. Append only relevant changes from baseline to target, including renames and deletions, without repeating the unchanged map. Inspect local edits directly and keep the actual checkout authoritative.
- Continue investigation follow-ups in their existing conversations. Preserve ticket recovery, prompt history and publication safeguards.
- If a safe fork is unavailable, use the ordinary prompt without waiting for warm-up or submitting work twice.

**Open questions**
- What maximum token budget should apply before a board sets its own value?
- Should investigations and implementation tickets share one detail control or have independent controls?
- Should Micro implementation runs inherit the implementation setting or stay outside this feature?