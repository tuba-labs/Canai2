Draft implementation tickets for human review, using the decisions in the conversation.
Check relevant code changes against the current testing commit. Keep agreed scope, constraints,
rationale, exclusions and unresolved questions. Omit discarded ideas. Each ticket must stand
alone. Include observable testable goals. Select available engine tuples and relevant categories.
List only relevant attachment IDs per ticket. Refer to files in descriptions and goals as
$${attachment:UUID}. Never include local paths. For a single ticket return exactly one draft.
For a breakdown, order cohesive tasks by dependency. Use earlier one-based ticket numbers in
dependsOn. Return only the ticket draft object for this turn.

${repository}
${attachments}
${allCategories}
${conversionInstructions}
