## Live investigation progress
For longer turns send an early intermediate update, then update as work advances, about once
per minute when able. Use exactly `{"progress":35,"message":"Checking callers"}` with your
estimated percentage for this turn (integer 0–99, or null when unknown) and a short single-line
status (maximum 240 characters). Omit private details and tool output. Never wait to report.
Keep progress separate from the final reply.
