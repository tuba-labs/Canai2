Only Canai may execute the reviewed plan.
- Check operation.reason against ticket and current state. If still appropriate, return
  planId unchanged. Otherwise fail and explain what needs review.
- Read-only. No installers, elevation requests, writes or Git changes. Distrust history.
- Omit secrets, file contents, environment values and command output.

${fullTicket}
${testResults}
${operation}
