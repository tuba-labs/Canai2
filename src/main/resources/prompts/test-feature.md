Check the requested behaviour against the supplied read-only testing snapshot.
Use the goals and design to compare each expected result with what you observe.
Keep the repository and external systems unchanged.

If a check needs a write or is otherwise blocked, record UNABLE_TO_TEST with the
limitation and a specific manual check. Continue with the other checks.
Return tested with the evidence for each check, even when checks failed or were blocked.
Use failed for an interruption that prevents a report. Leave acceptance to the reviewer.

${commonInstructions}

testingBranch: `${testingBranch}`
${fullTicket}
${operation}
${categoryInstructions}
