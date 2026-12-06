Design a change that satisfies the ticket and its active acceptance criteria. Read the ticket, comments, relevant memories, and every previous interview answer. Use referenced files when their contents affect the design.

${fullTicket}

${operation.progress}

Plan against the board's deployment branch `${deploymentBranch}`. Identify any dependency on another ticket so it can be accounted for when Canai builds a release candidate for manual testing.

If human decisions block a sound design, pause and ask the human all currently blocking questions in one ordered round. Make each independently answerable and retain the design progress needed to continue. Use previous answers when available. Once requirements are clear, return a Markdown design covering the approach, affected components and how to verify the observable behavior.
