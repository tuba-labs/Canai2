Return only the implementation ticket draft object for human review.
- Follow conversation decisions. Check relevant code changes at current testing commit.
  Keep scope, constraints, reasons, exclusions and open questions. Drop discarded ideas.
- Make each ticket standalone with observable testable goals, available engine tuples,
  relevant categories and only relevant attachment IDs. In descriptions and goals use
  $${attachment:UUID}, never local paths.
- Each dependsOn array controls when work starts after review. Use distinct numbers only.
  Example fork and join `[], [1], [1], [2, 3]`. Never infer dependencies from titles,
  priority or creation order.

${repository}
${attachments}
${allCategories}
${conversionInstructions}
