Consolidate ticket statistics into a single hierarchical table
Background
The current ticket report contains several overlapping sections (Agent activity, Ticket time, Timing log and Agent time). These repeat information, use different accounting methods and make it difficult to understand where time and money are spent.

Replace these sections with a single consolidated statistics table.
Proposed layout
Ticket statistics
Elapsed: 1h 30m · Active: 1h 20m · Estimated cost: $5.63 · Status: In progress
Activity	Time	Share	Input	Cached	Output	Cost
Waiting in To do	5s	<1%	—	—	—	—
▸ Classification	3s	<1%	5,744	0	15	$0.01
▸ Iteration 1	54m	60%	120k	1.2M	18k	$3.41
Human input	10m	11%	—	—	—	—
▾ Iteration 2	25m	28%	80k	800k	12k	$2.21
▸ Investigation	5m	6%	20k	200k	3k	$0.55
▾ Implementation	18m	20%	55k	550k	8k	$1.51
Researching	2m	2%	10k	100k	1k	$0.22
Planning	1m	1%	5k	50k	1k	$0.15
Coding	5m	6%	30k	300k	5k	$0.93
Running tests	9m	10%	—	—	—	—
Reviewing changes	1m	1%	10k	100k	1k	$0.21
▸ Review	2m	2%	5k	50k	1k	$0.15
Merge queue	30s	<1%	—	—	—	—
Merge execution	22s	<1%	—	—	—	—
Total	1h 30m	100%	205.7k	2M	30k	$5.63
Illustrative data.
Requirements
Hierarchy
- Present activities in chronological order where applicable.
- Support expandable and collapsible rows.
- Group runs by iteration and stage.
- Group agent activities under their respective runs.
- Hide the iteration level when there is only one iteration.
- Hide redundant hierarchy levels that provide no additional information.
- Expand the current iteration by default.
- Preserve expansion state during automatic refreshes.
Time accounting
- Every second of ticket elapsed time must be accounted for exactly once.
- Parent rows aggregate their children without double counting.
- All percentages use total ticket elapsed time as their denominator.
- Preserve existing activity detection and measured test duration precedence.
- Separate resource waits from agent activity.
- Account for workflow overhead and otherwise unattributed time.
- Maintain the distinction between elapsed time and active time in the summary.
Include the following activities when applicable:
- Waiting in To do
- Worker queue
- Classification
- Investigation
- Implementation
- Review
- Resource wait
- Human input
- Manual testing
- Paused
- Merge queue
- Merge execution
- Workflow overhead
Preserve existing agent activity categories:
- Researching
- Planning
- Coding
- Running tests
- Diagnosing failures
- Reviewing changes
- Other or unreported
Token usage and cost
- Display uncached input, cached input, output tokens and estimated cost in separate columns.
- Aggregate token usage and cost through the hierarchy.
- Investigate whether incremental token usage from the configured harnesses can be attributed to individual agent activities.
- Implement activity-level attribution where reliable data is available.
- Otherwise, display usage and cost at the lowest reliably supported hierarchy level.
- Never distribute token usage or cost proportionally to elapsed time.
- Preserve existing pricing calculations and saved rates.
- Calculate totals using unrounded values.
Distinguish between different types of missing data:
Display	Meaning
—	Not applicable
…	Pending data
N/A	Data unavailable
0	Measured zero
$1.23+	Partial total
Provide a tooltip explaining partial totals and identifying missing runs.
Presentation
- Hide zero-duration activities without token usage or cost.
- Right-align numeric columns.
- Use consistent duration formatting.
- Display positive percentages below 1% as <1%.
- Use subtle horizontal background bars in the Share column.
- Visually distinguish parent rows and totals.
- Abbreviate large token counts using k and M, with exact values available on hover.
- Move accounting explanations into tooltips.
- Display running operations with a spinner and continuously updated duration.
- Avoid displaying "No response" for operations that are still running.
- Ensure copied table content remains readable.
Technical diagnostics
Preserve existing technical execution measurements in a separate, collapsed Execution details section accessible from the relevant run.
- Model response time
- Test command execution time
- Other command execution time
- Unattributed time
- Timing data availability
These measurements overlap with agent activities and must not contribute additional time to the main table.
Remove redundant sections
Remove the existing standalone sections replaced by the consolidated table:
- Agent activity
- Per-stage duplicate activity tables
- Ticket time
- Timing log
- Agent time
- Separate token usage tables
- Breakdown by run
Preserve all meaningful information through the new hierarchy, summary, tooltips or execution details.