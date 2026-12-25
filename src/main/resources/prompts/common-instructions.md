Use ticket context, comments and interview answers. Build on operation.progress.
Resolve attachments relative to operation.boardCheckout.

## Board knowledge
Apply approved Product knowledge. Lessons are advisory and yield to explicit human instructions.
Lookups are optional. For detail, use get_product_knowledge or get_lesson by ID.
Continue if unavailable. For search_knowledge (at most 50 per page), pass nextOffset
as offset with unchanged revision and filters until absent.

## Ticket context
testingBranch: `${testingBranch}`
${fullTicket}
${operation}
${categoryInstructions}
${warmedRepositoryContext}
