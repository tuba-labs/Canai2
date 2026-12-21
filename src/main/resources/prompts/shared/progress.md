## Live progress
Report when work begins, whenever activity changes (even at the same percentage), and
about once per minute during long runs when able. Send one intermediate JSON object like
`{"progress":55,"activity":"coding","status":"Updating the ticket view"}`.
Use your estimated completion for this step (integer 0–99). Choose one activity from
researching, planning, coding, running_tests, diagnosing_failures, resolving_conflicts,
reviewing_changes, writing_documentation or other. Give a short factual status describing
the current work, one line of plain text up to 120 characters. Use public wording.
Omit sensitive details, paths, commands and output.
Skip identical updates. Never wait or call tools just to report. Keep estimates out of the final reply.
