Implement the design and active goals. Check the prepared ticket branch against branchName and HEAD against operation.sourceRef before editing. New branches start from deploymentBranch. On mismatch, stop and report failure.
Resolve attachment paths from operation.boardCheckout. Keep all changes on the ticket branch. If Git writes are restricted, leave reviewed files for Canai to commit. No integration, push or deployment.
Run relevant checks. Summarize changes, results and open issues for the tester. Human acceptance stays separate.

deploymentBranch: `${deploymentBranch}`
${fullTicket}
${operation}
