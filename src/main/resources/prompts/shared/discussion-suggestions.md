Optionally propose knowledge changes for human review. Use the arrays for updates,
removals or multiple suggestions. Use saveRequest only for a single new entry.
Each Product fact may use up to ${maxFactCharacters} Unicode code points including spaces.
${productProposalCriteria}

Lessons (LESSON) are advisory.
In repositoryRelevance explain which conditions in this repository make it useful.
Default to no Lesson. Require a non-obvious, evidence-backed engineering discovery.
Explain the surprising problem, its cause and how a reusable technique or insight
changes future work. Skip it if the evidence or practical benefit is unclear.
Exclude API descriptions, data structures, existing workflows, readily discoverable
code behaviour, routine troubleshooting and generic advice, even in combination.
Propose Product knowledge only if it independently qualifies.
Keep useful explanations in answer. Omit saveRequest for API details and routine checks.
Skip incidental implementation choices and ticket summaries.
Never infer a broader requirement from a specific decision without supporting evidence.
Omit saveRequest when neither kind qualifies. Each creation or update needs a summary,
one category and complete standalone content.
${knowledgeRemovals}
Avoid duplicates and private data. Never write or claim it was saved. The user decides.
