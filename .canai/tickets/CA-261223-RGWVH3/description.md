## Purpose

Measure how frequently human review changes the AI’s recommended decisions. Consistently high agreement may indicate that some review steps add little value. Agreement alone cannot establish whether a reviewer is paying attention.

## Scope

Cover requirements interviews in Investigations and interview questions in Needs input. Show AI recommendations immediately, preserving the existing human decision and submission workflow.

Extend the shared question contract to support an optional, structured recommendation that can be compared with the final human answer. Preserve the recommendation associated with the original question. Never infer a recommendation from option ordering or explanatory prose.

## Measurement rules

- Compare directly comparable answers against their explicit AI recommendation.
- Count matching answers as agreement and different answers as disagreement.
- For free-text questions, measure whether an explicit nonblank default was changed. An unchanged default counts as agreement and a changed default counts as disagreement. Exclude free-text questions without a nonblank default. Existing optional suggestions alone do not constitute a default.
- Report explicit skips separately and exclude them from the agreement and disagreement percentages.
- Exclude unanswered questions and questions without a comparable recommendation from the percentages.
- Record each Investigation question when its answers are submitted. For Needs input, use the final answer when the round resumes, since answers remain editable until then.
- Count each question once across edits, retries, reopening and application restarts. Keep historical records without structured recommendations readable and exclude them from the comparison.

## Reporting

Provide board-wide statistics showing agreement and disagreement counts, percentages, the number of comparable decisions and skipped questions. Calculate percentages using only comparable final decisions. Make the results available for both Investigations and Needs input.

## Exclusions

No chat ratings, conversational sentiment analysis, AI interpretation of free-text meaning, individual reviewer tracking, delayed recommendations or automatic removal of human approval requirements.

## Open questions

- When a human selects the built-in Other option and supplies a comment instead of choosing a recommended option, should that count as disagreement or be reported separately as an alternative answer?