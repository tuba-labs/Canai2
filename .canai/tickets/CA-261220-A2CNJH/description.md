Reduce testing merge times by giving merge agents the verification evidence collected during implementation and tightening the rules for running the full test suite.

## Background

Three of the five recently investigated merges ran full Maven verification. Two spent 5 minutes and 44 seconds each running Maven. One was a clean merge where the only intervening testing change was CSS. All five agents reported that they reused no implementation evidence.

The current merge instructions encourage reuse, but the rendered merge prompts omit successful implementation summaries. TicketStepHistory supplies progress from questions and failures within the current step. TicketImplementation records the published source revision, but the merge checkpoint does not independently identify the successful implementation exchange when there is no implementation report.

## Implementation

Make successful implementation verification evidence available to initial and resumed merge agents. Associate it with the exact implementation exchange and published source revision, including implementations without optional reports. Capture the checks performed, results, scope and remaining verification gaps. Distinguish evidence covering the final content from checks performed before subsequent edits.

Keep implementation evidence separate from merge progress. Preserve it across automatic merge retries and reassess its applicability against the current source, testing target and conflict resolutions. Replace stale evidence after rework. Existing tickets without suitable evidence must remain mergeable.

Update the bundled implementation and merge prompts, their resume variants and the repository engineering guide consistently. Preserve prompt override inheritance and existing customization review behavior.

## Merge verification policy

- For clean merges with unchanged testing inputs and applicable successful implementation evidence, reuse the covered checks.
- When testing has advanced, inspect the intervening changes and run focused verification covering the actual interactions. Compile combined Java changes and run relevant tests where applicable.
- After conflict resolution, run focused unit tests and affected automated integration scenarios appropriate to the resolution.
- Missing or incomplete evidence requires relevant focused checks. It does not independently justify full verification.
- Reserve full verification during ordinary merges for a specific, broad interaction risk introduced by intervening changes or conflict resolution. Require the agent to explain that risk and why focused verification is insufficient before running the full suite. Honor explicit user requests.
- Keep browser verification for presentation-only changes and skip manual integration tests during merge unless explicitly requested.
- Require the merge handoff to distinguish reused evidence, newly executed checks, their results and remaining gaps.

## Scope boundaries

Keep full verification mandatory for release candidates. Preserve implementation verification requirements, Git publication safeguards, merge retry behavior and existing restart and deployment scheduling. Do not introduce a blanket prohibition on full verification or weaken conflict validation.

Cover the workflow and prompt contracts with offline fixtures and synthetic agent replies.