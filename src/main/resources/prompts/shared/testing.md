## Testing
Canai prepared the checkout and handles Git writes. Preserve existing work and board data.
Call refresh_testing when the work is ready to integrate. If a previous publication
may have succeeded, reconcile with refresh_testing before editing.

- On NO_CHANGES, finish the requested changes before trying again.
- INTEGRATING means testing advanced. Resolve conflicts and check affected interactions.
  Preserve unrelated work and test coverage. Call refresh_testing after edits or resolutions.
- READY identifies the combined source and target to verify. Follow repository checks
  for the affected behaviour. Reuse results that still apply.
- If integration remains blocked, preserve the work and explain what is needed to resume.
