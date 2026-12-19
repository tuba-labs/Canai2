Introduce a new version of the implementation reply contract for initial and resumed implementation. Replace filename-based proposedMemories in new replies with distinct structured collections for Product knowledge proposals and Lessons. Allow creation and updating by stable entry ID, with Canai allocating IDs for new entries.

Update the bundled implementation prompts to explain the distinction. Product knowledge captures durable product behaviour, human-facing features, rules and reasons that deserve human agreement. Lessons capture reusable engineering discoveries, pitfalls and techniques that help future agents. A discovery may produce both when the contents serve different purposes.

Instruct agents to consult supplied context and MCP before creating entries, avoid duplicates and temporary ticket summaries, and return empty collections when nothing qualifies. Lessons must never override approved Product knowledge or explicit human instructions. A rejected product proposal must not be repackaged as a lesson to bypass review.

Validate replies and submit both kinds through the staged post-merge workflow. Preserve compatibility with saved implementation contracts v1 through v4 and their recovery paths. Keep all catalog mutations under Canai's control and preserve existing failure and Needs input outcomes.

Depends on CA-261218-ULYEVP.