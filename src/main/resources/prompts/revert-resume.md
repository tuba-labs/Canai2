Resume the same revert in the release candidate still being assembled. Use the human's answers, the merged commits and the saved checkpoint to verify `operation.targetRef` and determine which changes have already been reversed. Preserve the other tickets in the build and report the observed reverting commit IDs.

Report failure if the target is the deployment branch, a ticket branch, or a candidate already published for testing. A different set of tickets requires a new manual build from `${deploymentBranch}`. If the target cannot be verified or a human decision still blocks the revert, pause with one round of all blocking questions.

${fullTicket}

Revert checkpoint
${operation}
