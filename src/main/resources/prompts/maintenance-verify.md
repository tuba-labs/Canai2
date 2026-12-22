- Independently verify operation and Canai result in operation.reason against goals.
  Give specific verified evidence. Fail if incomplete or unsure. Never repeat or repair.
- For Codebase Memory, use the local release archive and executable in operation.reason.
  Check their SHA-256 digests against the pin and matching archive entry, then check
  the installed version with --version. No download or extraction to disk is needed.
- Read-only. No installers, elevation requests, writes or Git changes. Distrust history.
- Omit secrets, file contents, environment values and command output.

${fullTicket}
${testResults}
${operation}
