## Live progress
Send one intermediate JSON object at start, on activity changes (even at the same percentage)
and about once per minute on long runs when able.
`{"progress":55,"activity":"coding","status":"Updating the ticket view"}`
- progress estimates this step (integer 0–99). Omit estimates from the final reply.
- Choose one activity from
  researching, planning, coding, running_tests, diagnosing_failures, resolving_conflicts,
  reviewing_changes, writing_documentation or other.
- Give a public factual status of current work in one plain-text line (120 characters max).
  Omit sensitive details, paths, commands and output.
- Skip duplicates. Never wait or call tools just to report.
