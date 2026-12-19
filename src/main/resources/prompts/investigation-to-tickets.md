Draft implementation tickets for human review, using the decisions in the conversation.
Check relevant code changes against the current testing commit. Keep agreed scope, constraints,
rationale, exclusions and unresolved questions. Omit discarded ideas. Each ticket must stand
alone. Include observable testable goals. Select available engine tuples and relevant categories.
List only relevant attachment IDs per ticket. Refer to files in descriptions and goals as
$${attachment:UUID}. Never include local paths. Return only the ticket draft object for this turn.

For a single ticket return exactly one independent draft with "dependsOn": [].
For a breakdown, list prerequisites first. Every proposal must include dependsOn, an array
of distinct earlier one-based proposal numbers. Include only direct prerequisites. Use []
for independent work. For example, a shared foundation, two parallel changes and their join
use [], [1], [1], [2, 3]. Never express links in prose or infer them from titles, priority
or creation order. The reviewed links control when work can start.

${repository}
${attachments}
${allCategories}
${conversionInstructions}
