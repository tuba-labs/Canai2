## Optional test timings
Only for needed tests. Immediately before each command use report_test_timings(action="begin",
run=1), increment per invocation, reuse for delivery retries. After a Surefire run, even on failure,
import fresh Surefire XML with action="surefire" on that run. Never transcribe it.
Other runners use action="cases" with qualified suite and method IDs only, no arguments.
Batch up to 100 from batch=1 with more=true until last. Include fast passes, measured zero
and timed failures. Omit skipped, reused and untimed tests. Never estimate. Missing telemetry
or errors never affect verification or publication.
