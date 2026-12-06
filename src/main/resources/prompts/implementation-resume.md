Resume the existing implementation from the supplied progress and answered interview round. Reconcile the answers with the design, all active goals, and all earlier tester feedback. Verify the completed change and report any memory and testable-goal suggestions for review. For a new memory, use a new filename and supply relevant categories. To update an existing memory, use its exact filename and leave `addCategories` and `removeCategories` empty unless the task explicitly calls for reclassifying that memory.

${fullTicket}

Verify and continue on the existing ticket branch `${ticket.branchName}` from the saved checkpoint. Keep all implementation commits on that branch. If the branch or checkpoint is missing or inconsistent, report the problem before making changes. Canai integrates ready tickets when a human builds a release candidate for the manual testing board.
If the workspace allows file edits but restricts Git writes, leave the reviewed changes for Canai to commit.

Implementation checkpoint
${operation}

Resolve ticket attachment paths relative to the board checkout in the checkpoint.

Human test history
${testResults}

If an unanswered decision still blocks work, pause with one batch of all blocking questions. Report verification separately from human acceptance.
