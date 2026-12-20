## Purpose

Make it easy to understand where a ticket spends its time, particularly what the agent actually does during Design, Implementation and Merge. The current timing summary combines different stages into Agent work and requires users to reconstruct durations from individual attempts and history entries.

## Primary requirement

Record time as a hierarchy and present a clear activity table on the ticket details page. The activity table is the most important deliverable.

The following example illustrates the desired presentation for an Implementation stage.

| Activity | Time | Share |
|---|---:|---:|
| Researching | 2m 10s | 19% |
| Coding | 5m 40s | 50% |
| Running tests | 2m 30s | 22% |
| Reviewing changes | 1m 00s | 9% |
| **Total agent work** | **11m 20s** | **100%** |

Make this breakdown available for individual stages and total agent work across the ticket. Users should be able to see the activity totals without inspecting individual runs.

## Timing hierarchy

Preserve the relationship between ticket, testing iteration, workflow stage, agent work, activity and contributing time intervals. Use stable identifiers to associate recorded intervals with their parent and originating exchange. Aggregate repeated activities, retries and resumed attempts under the appropriate stage while retaining their individual evidence.

Support these activity categories across stages.

- Researching
- Planning
- Coding
- Running tests
- Diagnosing failures
- Resolving conflicts
- Reviewing changes
- Writing documentation
- Other or unreported

Each activity's share is calculated against its parent's agent work duration. Child durations must reconcile with their parent without counting overlapping time twice.

Expandable subrows beneath individual activities would be useful for inspecting contributing attempts or more detailed measurements. This is a secondary enhancement. Prioritize the recorded hierarchy and activity table over additional drill-down controls.

## Collecting activity information

Extend the existing agent progress protocol with a structured activity and an optional short, safe status message. Ask the agent to report when its activity changes, including when its completion percentage stays the same.

Canai measures elapsed time between reports using its own clock. Agent-reported activity durations are approximate. Existing measured test command intervals take precedence over reported activities. Keep resource waits separate and preserve the existing handling of overlapping measurements. Account for uncovered time explicitly as unreported.

Preserve percentage-only progress compatibility and existing interactive progress messages. Keep live updates transient and persist the resulting timing evidence through the existing ticket storage conventions. Keep raw execution events, command output and sensitive information out of ticket history.

Where available, show the current activity, elapsed activity time and short status on the running board card. Preserve existing worker queue and resource queue behavior.

## Workflow timing summary

Provide a visible summary showing elapsed time, agent work and waiting time for Design, Implementation and Merge. Distinguish the initial Ready wait in To do from subsequent worker queues, and distinguish waiting for the merge lock from performing the merge.

Show actual wall-clock time from first Ready in To do until first arrival in Manual test, including interruptions. Retain the existing active-time calculation separately. Identify human input and paused intervals and keep subsequent rework iterations distinguishable.

Record the Begin manual test hook's start, completion and outcome for each relevant testing iteration. Show the delay between entering Manual test and starting the hook separately from hook execution time. Exclude both from the Ready-to-Manual-test duration. Preserve existing hook execution and locking behavior. External deployment duration is outside scope.

## Compatibility and presentation

Reuse existing timing events, stage transitions and prompt telemetry wherever possible. Retain the detailed technical timing, token usage and cost information. Historical tickets must remain readable, with unavailable measurements indicated honestly. Do not fabricate historical activity classifications or hook timings.

Follow the repository's ui-design skill. Keep the timing presentation compact, aligned and readable on narrow screens.