Update ticket prompt generation to supply the current ticket directly, including its existing comments, goals, design and interview context. Automatically select relevant Product knowledge through ticket categories and direct associations, and select relevant Lessons through the same categories.

Keep Product knowledge facts inline as complete text. Preserve the existing fact classification threshold of fewer than 200 Unicode code points. Represent longer Product knowledge entries and Lessons with stable IDs and summaries that the agent can resolve through MCP. Do not expose knowledge storage paths. Deduplicate overlapping category and direct selections and use deterministic ordering.

Provide clearly separated Product knowledge and Lessons sections, including corresponding template variables, field selections, placeholder help and examples. Retain compatibility for existing board and application prompt overrides through the established template upgrade mechanism.

Record the knowledge revision used for each rendered invocation using the existing optional contextRevision field. Ensure MCP retrieval resolves that revision. A resumed invocation may use newly available knowledge while retaining its existing source checkout. Keep ordinary prompt previews free of ticket history mutations.

Depends on CA-261218-7E4A8B.