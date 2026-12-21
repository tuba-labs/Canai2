## Background

The Release Candidate page currently prevents releases when implementation tickets have no testable goals, incomplete manual testing or failed manual tests. Tickets without testable goals are perfectly valid. Outstanding manual test results should inform the release decision while leaving that decision with the user.

## Required behaviour

Apply the following rules consistently when building and accepting a release candidate.

| Manual test results | Release behaviour |
|---|---|
| No testable goals | Allow without warning |
| All goals passed | Allow without warning |
| Incomplete testing | Allow with warning |
| Failed testing | Allow with warning |

**Ready for history remains mandatory** for every included ticket at both stages, regardless of its manual test results.

## Release interface

- Display actionable warnings on the Release Candidate creation page and the board's release controls, including saved drafts and candidates awaiting acceptance.
- Identify each affected ticket and distinguish failed testing from incomplete testing.
- Clearly separate warnings from blocking issues. Warnings alone must leave Start release and Accept release enabled.
- Do not request testable goals for tickets without any goals.
- Keep displayed warnings current when test results change.

## Workflow and safeguards

Separate advisory manual test results from blocking release conditions in `ReleaseReview`. Apply the same policy throughout server-side release validation, including preparation retries and final checks before tagging.

Preserve existing release membership, revision verification, readiness checks and safeguards against unfinished work. Preserve the recorded manual test results when releasing. A release must never automatically convert failed, incomplete or absent tests into passed tests.

Keep the change scoped to the release workflow. Existing manual testing, AI verification, maintenance acceptance and recovery requirements remain unchanged.

Update regression coverage that currently expects incomplete or failed manual testing to prevent releases.