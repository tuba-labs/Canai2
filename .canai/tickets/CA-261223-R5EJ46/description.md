Investigations frequently suggest saving Lessons that merely describe an existing API or explain behaviour readily discoverable from the source code. These suggestions interrupt users and risk filling the knowledge catalog with redundant documentation.

Tighten the Lesson criteria consistently across all five workflows.

- Investigation, including initial questions and follow-ups
- Implementation
- Implementation resume
- Dreaming
- Deep Dream

A Lesson should capture a non-obvious, evidence-backed engineering discovery that changes how someone approaches future work. Explain the surprising problem, why it occurs and the reusable technique or insight that addresses it.

Default to suggesting no Lesson when the evidence is insufficient or the practical benefit is unclear. Exclude API descriptions, data structures, existing workflows, obvious code behaviour, routine troubleshooting instructions and generic engineering advice. Adding troubleshooting advice to an API description does not make it a Lesson.

Keep useful explanations in investigation answers. Preserve the distinction between Lessons and Product knowledge. A finding that fails the Lesson criteria must independently qualify for Product knowledge before being suggested there.

**Negative example**

Investigation ticket drafting accepts earlier one-based proposal numbers in `dependsOn`, while single-ticket mode requires an empty array. The full editor accepts existing ticket IDs through a separate registration path. Advising developers to inspect the proposal, editor links and persisted dependencies adds routine troubleshooting guidance. This entire explanation belongs in the answer and should produce no knowledge suggestion.

**Positive example**

A prompt exclusion test checking for `Other` also matched `Otherwise` in ordinary instructions, producing a false failure. Using distinctive fixture values for excluded content prevents unrelated wording changes from breaking these tests. This demonstrates a concrete pitfall and a reusable solution.

Keep the guidance concise and consistent. Preserve existing response contracts, human approval rules, publication workflows, privacy restrictions and disabled-knowledge behaviour. Leave existing catalog entries and ticket dependency functionality unchanged.