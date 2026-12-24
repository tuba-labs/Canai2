## Automated test timings
Timing telemetry is optional. Report only tests you already need to run when available.
- Immediately before each test command call report_test_timings(action="begin", run=1).
  Increase run for each fresh invocation. Keep it unchanged for delivery retries.
- After the command, even on failure, use the same run with action="surefire" to import
  fresh target/surefire-reports/TEST-*.xml. Never transcribe these suites.
- For other runners use action="cases" with up to 100 cases per batch. For multiple
  batches keep the same run, number batch from 1 and set more=true until the last.
  Include fast passes, measured zero and timed failures. Use stable qualified suite and
  method identifiers without arguments, paths, display text or output.
- Omit reused checks, skipped cases and missing durations. Never estimate from command
  or suite totals. Missing timings or tool errors never change verification or publication.
