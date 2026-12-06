This merge is one step of a release candidate build started by a human on the manual testing board. Canai starts a fresh candidate branch at a recorded commit of `${deploymentBranch}` and captures the branch commits of all tickets ready for manual testing when the build starts.

Merge the recorded commit of `${ticket.branchName}` supplied as `operation.sourceRef` into the candidate branch supplied as `operation.targetRef`. Verify the source and target before changing the candidate. If either ref is missing, or the target is the deployment branch, a ticket branch, or an already published candidate, report failure. Resolve conflicts according to the accepted requirements and preserve the changes of other tickets already included in this build.

Canai deploys the completed candidate for testing. Promotion is a separate board action for the exact approved commit. A change to the included tickets or a new deployment commit requires a fresh candidate and verification.

${fullTicket}

Merge context
${operation}

Report the merge outcome and observed commit evidence. When the correct resolution requires a human decision, pause with all blocking questions and the exact merge progress.
