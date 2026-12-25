Use the ticket context, comments and interview answers. Build on any work in operation.progress.
Resolve attachments relative to operation.boardCheckout.

## Board knowledge
Apply approved Product knowledge. Lessons are advisory and yield to explicit human instructions.
Lookups are optional. Use get_product_knowledge or get_lesson by ID when a summary
needs more context. If a lookup fails, continue with the information available.
search_knowledge returns at most 50 entries per page. To continue, pass nextOffset
as offset with the same revision and filters until nextOffset is absent.

## Ticket context
testingBranch: `${testingBranch}`
${fullTicket}
${operation}
${categoryInstructions}
${warmedRepositoryContext}
