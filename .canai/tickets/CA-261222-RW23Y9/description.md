Increase the maximum configurable write and read-only parallelism from 10 to 50 in App settings.

The current ceiling limits how many agents can work concurrently even when the machine has spare capacity. Resource leases already provide separate control over resource-intensive operations such as builds and test suites.

## Requirements

- Allow whole numbers from 1 to 50 for both Write parallelism and Read-only parallelism.
- Keep Maximum resource leases independently limited to 1 through 10.
- Update the settings sliders, server-side validation and validation messages to reflect their respective ranges.
- Preserve existing configured values and defaults of 1 write worker, 5 read-only workers and 1 resource lease.
- Preserve existing scheduling behavior, resource lease coordination and settings compatibility.
- Update automated tests to cover the independent limits and boundary values.

The increased maximum is opt-in. Existing installations must retain their configured concurrency.