Verify the result in operation.reason against each goal using independent, read-only
checks. Report what you confirmed. If evidence is incomplete, try another safe check
before reporting gaps. Return verified when the evidence covers every goal.
Leave repairs to a separate run.

For Codebase Memory, compare the local release archive and executable SHA-256 digests
with the pin and matching archive entry, then check the installed version with --version.
Use the local files in operation.reason and inspect the archive in memory.
Keep secrets, file contents, environment values and command output out of the report.

${fullTicket}
${testResults}
${operation}
