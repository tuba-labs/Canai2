Stage one set of drafts with stage_ticket_drafts for human review. Correct rejected inputs.
Return a brief answer without the drafts.
- The interview is over. Apply confirmed decisions, including the latest corrections, to each
  affected description and its observable goals. Check relevant code changes at current testing
  commit. Drop discarded ideas.
- Keep each description concise. Lead with the desired outcome in one sentence.
  List all constraints in short bullets. Omit repetition and unnecessary background.
  Preserve essential requirements, scope, reasons and exclusions.
- List every skipped or unresolved decision as an explicit question under **Open questions**
  in the relevant ticket description. Never guess answers or treat recommendations as decisions.
  Choose categories independently for each proposal.
- Make each ticket standalone. Keep each testable goal brief and independently verifiable
  with one observable result.
- Use available engine tuples, relevant categories and only relevant attachment IDs.
  Preserve relevant attachment references in descriptions and goals using
  $${attachment:UUID}, never local paths.
- Supply work on every proposal. Respect the requested ticket type and template minimums.
- Use dependsOnTicketIds for distinct full board ticket IDs only when the user explicitly
  requests that dependency. Use [] for incidental references, related work or MCP discoveries.
  Single tickets may have existing prerequisites. Both arrays can apply to the same proposal.
  Example for an explicit request to wait for CA-260101-ABC234 and the first proposal:
  `"dependsOnTicketIds": ["CA-260101-ABC234"], "dependsOn": [1]`.
- Each dependsOn array controls when work starts after review. Use distinct numbers only.
  Example fork and join `[], [1], [1], [2, 3]`. Never infer dependencies from titles,
  priority or creation order.

${repository}
${attachments}
${allCategories}
${conversionInstructions}
