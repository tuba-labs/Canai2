Show each board’s current **Slowest tests** ranking even when the selected dashboard period has no activity. A fixed time window can hide useful results on quiet boards and let older runs mask recent improvements on busy boards.

- Ignore the selected period only for **Slowest tests**. Keep other dashboard metrics responsive to the selected period.
- Preserve existing test identities and board isolation. Apply the existing non-date filters before selecting each test’s measurements.
- Use each test’s five most recent valid measurements by measurement time, or all valid measurements if fewer than five are available. Continue to include timed failures.
- Calculate Runs, Average, Maximum and Total from that same set and rank by descending average.
- Do not expire measurements by age, require or inspect source files, or reset measurements when code changes.
- Add a small exclamation icon beside the **Slowest tests** heading. On hover and keyboard focus, show a tooltip explaining that the ranking uses each test’s five most recent measurements, or all if fewer, regardless of the selected dashboard period.

**Open questions**

- Should manual clearing be available for individual tests, the board’s entire test list, both or neither?
- Should older measurements stay in storage or be permanently deleted when they fall outside a test’s latest five?