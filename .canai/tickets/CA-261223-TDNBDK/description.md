## Purpose

Make it easy to see how frequently human review changes AI recommendations across the board. Consistently high approval rates may help identify review steps worth reconsidering. Agreement alone cannot establish whether reviewers are paying attention.

## Dashboard

Add a compact section to the existing Dashboard using the recommendation measurements defined in `CA-261223-RGWVH3`.

Show the following figures for the selected board and Dashboard period.

- Approvals — final human answers matching the AI recommendation, with count and percentage.
- Disagreements — final human answers differing from the AI recommendation, with count and percentage.
- Total comparable decisions.
- Skipped questions, reported separately.

Include both Investigation requirements interviews and Needs input interviews. Show combined board-wide totals and distinguish the contributions from each workflow.

## Calculation rules

Calculate each percentage using the combined number of approvals and disagreements as the denominator. Exclude skipped, unanswered and non-comparable questions from both percentages. For free-text answers, use the existing measurement of whether an explicit nonblank default was changed.

Reuse the recorded measurements without introducing duplicate collection or independently interpreting answers. Count each finalized decision once, including across edits and retries.

Show a clear empty state when the selected period contains no comparable decisions. Avoid presenting an unavailable rate as zero percent.

## Integration

Respect the existing Dashboard period selection, including custom UTC ranges, and its manual refresh behavior. Keep the section consistent with the existing Dashboard layout and readable on narrow screens. Display recorded decisions even when the selected period has no AI execution usage.

## Exclusions

No individual reviewer tracking, chat ratings, conversational analysis, changes to interview behavior or automatic removal of human approval requirements.

## Open questions

- The underlying measurement ticket leaves the built-in Other answer unresolved. Should it count as disagreement or as a separate alternative? The Dashboard should follow the same classification as the measurement feature.