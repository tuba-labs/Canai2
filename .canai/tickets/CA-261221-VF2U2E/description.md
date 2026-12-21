## Background

Dreaming identifies possible regressions when implementation behaviour conflicts with approved Product knowledge. The current Acknowledge action dismisses the warning without correcting the knowledge, initiating corrective work or recording why the finding was dismissed.

Replace Acknowledge with three explicit outcomes that capture the user's decision and produce the corresponding result.

## Required outcomes

### Update knowledge

Use AI to generate replacement text for the affected Product knowledge entry, using the existing entry, finding, evidence and relevant repository context. Preserve the entry's identity, revision safeguards and decision history. Protect approved knowledge from unintended changes when the underlying entry has changed since the finding was recorded.

### Fix regression

Automatically register a single non-ready To do ticket of subtype `dreaming-followup`. Populate it with the regression, approved requirement, supporting evidence and observable acceptance criteria for correcting the discrepancy.

The subtype exists solely for statistical differentiation. It must behave identically to an ordinary Implementation ticket throughout editing, scheduling, design, implementation, AI testing, manual testing and completion. Preserve ordinary implementation defaults and permissions. Creating the follow-up must require no additional ticket registration or review step.

### Dismiss finding

Require the user to select a predefined explanation from an enum. Provide no free-text explanation field. Persist the selected reason with the decision.

## Resolution and history

Selecting any valid outcome immediately resolves the finding. The user's decision is sufficient. Follow-up ticket execution, testing and completion have no bearing on the finding's resolution. Subsequent overrides, edits or deletion of the follow-up ticket leave the finding resolved.

Retain the original finding, evidence, reviewed knowledge, selected outcome and decision time in Dreaming history. Include the dismissal reason or created ticket reference where applicable. Preserve previously acknowledged findings without inventing historical reasons.

Keep Start investigation available as an optional action on unresolved findings. Starting an investigation does not resolve the finding.

Prevent duplicate submissions from creating multiple follow-up tickets or applying the same knowledge change repeatedly. Surface failures clearly and protect against conflicting decisions.

## Scope and constraints

Apply these changes to possible regression findings concerning approved Product knowledge. Preserve ordinary Dreaming proposals, existing approval safeguards and advisory Lessons. Automatic Dreaming reviews must continue to leave regression decisions to humans.

The publication retry regression that prompted this discussion is outside this ticket. No separate implementation workflow or statistics dashboard is required.

## Open questions

- Which dismissal reasons should the enum contain? Are False positive and Already fixed the complete set?
- Does selecting Update knowledge authorize saving the AI-generated replacement immediately, or should the generated wording receive a separate human review before saving? The finding itself resolves upon selecting the outcome in either case.