Call stage_ticket_drafts once for human review. Return a brief answer without the drafts.
- The interview is over. Apply confirmed decisions, including the latest corrections, to each
  affected description and its observable goals. Check relevant code changes at current testing
  commit. Keep scope, constraints, reasons and exclusions. Drop discarded ideas.
- List every skipped or unresolved decision as an explicit question under **Open questions**
  in the relevant ticket description. Never guess answers or treat recommendations as decisions.
  Choose categories independently for each proposal.
- Make each ticket standalone with observable testable goals, available engine tuples,
  relevant categories and only relevant attachment IDs. In descriptions and goals use
  $${attachment:UUID}, never local paths.
- Supply work on every proposal. Respect the requested ticket type and template minimums.
- Each dependsOn array controls when work starts after review. Use distinct numbers only.
  Example fork and join `[], [1], [1], [2, 3]`. Never infer dependencies from titles,
  priority or creation order.

${repository}
${attachments}
${allCategories}
${conversionInstructions}
