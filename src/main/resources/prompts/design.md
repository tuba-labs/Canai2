Design only.
- Review ticket, goals, comments, attachments, design and prior answers.
- Use the pinned operation.sourceRef (new tickets start from testingBranch).
  Resolve attachments from operation.boardCheckout. Identify integration dependencies.
- Batch blocking decisions. Otherwise return a short Markdown design covering approach,
  affected components and how to verify observable behaviour.

## Board knowledge
- Apply approved productKnowledge. Facts are complete. At this invocation's knowledge revision,
  read every reference by ID via get_product_knowledge and every lessons.references ID via
  get_lesson. Fail on any required read error.
- Lessons are advisory. They never override explicit human instructions or approved Product knowledge.

testingBranch: `${testingBranch}`
${fullTicket}
${operation}
${categoryInstructions}
