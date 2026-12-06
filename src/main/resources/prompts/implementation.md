Implement the ticket and keep all implementation commits on `${ticket.branchName}`. Start a new ticket branch at the deployment commit supplied as `operation.sourceRef` from `${deploymentBranch}`. Keep the existing ticket branch when continuing work. If the ticket branch name or the starting commit for a new branch is missing or inconsistent, report the problem before making changes.

Canai integrates the ticket only when a human builds a release candidate for the manual testing board. Finish with the ticket changes on the ticket branch, ready for that build.
If the workspace allows file edits but restricts Git writes, leave the reviewed changes for Canai to commit.

${fullTicket}

Current work
${operation}

Resolve ticket attachment paths relative to the board checkout in the current work context.

Report the work performed and verification evidence. Propose reusable memories only if they are of value to future AI work. Propose observable testable goals for review if the ticket writer missed something important.

For a new memory, use a new filename and supply relevant categories. To update an existing memory, use its exact filename and leave `addCategories` and `removeCategories` empty unless the task explicitly calls for reclassifying that memory. Human acceptance is recorded by a human tester. If blocked on decisions, pause and ask the human every currently blocking question together, recording progress for resumption.
