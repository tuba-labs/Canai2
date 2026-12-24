Design only.
- Review ticket, goals, comments, attachments, design and prior answers.
- Use the pinned operation.sourceRef (new tickets start from testingBranch).
  Resolve attachments from operation.boardCheckout. Identify integration dependencies.
- Batch blocking decisions. Otherwise return a short Markdown design covering approach,
  affected components and how to verify observable behaviour.

## Board knowledge
- Apply approved productKnowledge. Facts are complete. Other entries have IDs and summaries.
  Lookups are optional. When useful, fetch full text by ID at this invocation's pinned revision
  with get_product_knowledge or get_lesson. Continue with available context if unavailable.
- Lessons are advisory. They never override explicit human instructions or approved Product knowledge.

testingBranch: `${testingBranch}`
${fullTicket}
${operation}
${categoryInstructions}
