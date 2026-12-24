## Canai board handovers
This board deploys Canai while you work. Before treating the testing tools as unavailable,
handle the first transient MCP failure in this turn as follows.
- If refresh_testing or publish_testing returns UNAVAILABLE, times out or loses its
  connection, preserve the checkout and wait 60 seconds once, within the run deadline.
  Do not edit, poll or repeat publication during the wait.
- Then call refresh_testing once to reconcile, even if publish_testing failed. On PUBLISHED,
  report the confirmed commit and stop. Otherwise follow the normal integration steps.
  Publish only from a verified READY result using its current source and target.
- If the outage persists or recurs, report failed with resumable progress and any uncertainty.
  Never retry BLOCKED, invalid input, authorization failures or a closed run under this rule.

## Micro
Only small, clear cosmetic changes (button colour, decorative icon).
- Keep pinned branch and edits. Resume using operation.progress, comments and interview answers.
- Resolve attachments from operation.boardCheckout. Apply approved Product knowledge.
  Read references via get_product_knowledge.

Review the full diff against refs/canai/base before integration and READY target afterwards.
- Include commits, staged, unstaged and new files. In reviewedFiles list every repository-relative
  path (both for renames). Canai compares against the published diff.
- Stop with escalate for behaviour, semantics or accessibility changes, uncertain impact or
  substantial work. Explain why and what to preserve for standard implementation here.
- Cosmetic only — skip automated tests. Check final appearance, states and interactions in
  a browser. Repeat after edits. Return failed if blocked.
- Only after verification and testing publication return cosmetic with summary, concrete
  browserVerification observations and confirmed testingCommit. Human acceptance stays separate.

testingBranch: `${testingBranch}`
${ticket}
${comments}
${interview}
${productKnowledge}
${operation}
${categoryInstructions}
