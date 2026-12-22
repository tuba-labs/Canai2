## Purpose

Give each release candidate (RC) its own testing board and let humans review the complete release before approving it. A ticket that passed during implementation may have regressed following subsequent changes. Testing must therefore cover the combined candidate revision, with independent results for every included ticket and goal.

Consolidate AI testing to avoid the overhead of sending every ticket back through implementation, repeatedly preparing environments and consuming separate agent sessions for related checks.

## Release branches and lifecycle

- Allow one active RC per board. Reject attempts to start another while one is active.
- Remove the shared deployment branch concept from board setup, settings, readiness checks, scheduling, release preparation and other affected workflows. Existing boards must remain usable without a configured deployment branch. Preserve existing repository branches and historical release records.
- When starting an RC, capture the current testing branch commit and eligible ticket membership. Create a uniquely named remote RC branch at that exact commit.
- Keep the candidate revision fixed throughout testing. Subsequent testing branch changes remain available for future releases and do not enter the active candidate.
- Retain every approved and rejected RC branch indefinitely. Canai must never automatically delete them. Humans may delete them manually.
- Human approval is required before release tagging or deployment. Remove the current behaviour that advances the deployment branch and invokes deployment during candidate creation. Preserve full release candidate verification requirements.

## Regular board

When an RC is active, provide an **Open release candidate** button leading to a dedicated board. Clearly identify included tickets on the regular board and disable their modification and workflow actions, including bulk operations. Enforce these restrictions server-side so stale browser pages and direct requests cannot bypass them.

Testing interactions for included tickets belong on the RC board. Unrelated tickets and subsequent implementations continue through the normal workflow. Preserve the existing testing iteration and historical results of each member ticket.

## Release candidate board

Use ${attachment:962f270c-0511-4a5c-9fa4-71ae093c1d6e} as the visual and interaction reference. Follow the repository's ui-design skill and existing board conventions.

Display the candidate identity, branch and captured commit. Provide three columns and a summary panel matching the mockup.

- **To test** contains untested and partially tested tickets, including tickets awaiting approval of AI evidence.
- **Tested OK** contains tickets whose goals have been approved or whose ticket-level result has explicitly been passed when no goals exist.
- **Test failed** contains tickets with outstanding failures.

Every new candidate starts with all included tickets untested, regardless of previous manual approvals, implementation AI results or earlier candidate results. Preserve previous evidence for reference without counting it towards the new candidate.

Show ticket titles, goal counts, passed and failed counts, and appropriate Pass, Fail and AI test actions. Support changing a verdict. Make tickets without test goals clearly distinguishable and allow explicit human Pass or Fail decisions without inventing goals.

Opening a ticket must provide its goals, test evidence, comments and relevant attachments. Update columns, counts and progress as results change. The summary must distinguish total tickets, passed and failed tickets and goals, outstanding tests and tickets without goals.

## AI regression testing

Support AI testing of an individual ticket and consolidated testing across the candidate. Provide **AI test all untested**, **Retest failed** and **Retest all** controls. Retesting all includes previously passed goals.

Execute against the captured RC revision. Group related checks and reuse environment setup where practical. The RC owns the testing workload without creating additional implementation tickets or re-entering the implementation and merge workflow for every member.

Capture a separate result for every tested goal, including its original ticket and goal identifiers, exact goal text, tested revision, verdict and supporting evidence. Distinguish passed, failed and unable-to-test results. Preserve earlier attempts and support recovery from interrupted testing.

AI testing must not automatically approve goals. Provide a separate human-initiated **Approve AI-passed goals** bulk action that applies only to eligible current passing evidence. Preserve explicit human failures and blocked decisions. Clearly distinguish human testing from human acceptance based on AI evidence. Failed, unavailable, outdated and untested evidence must never be treated as an AI pass.

## Human release decisions

Provide **Approve RC** and **Reject RC** actions with a decision comment field and a summary of outstanding warnings. Humans remain responsible for the release decision. Failed, incomplete and untested goals produce warnings but do not prevent approval. Preserve existing technical safeguards against stale decisions, changed release inputs and invalid publication state.

- **Approve RC** tags the exact tested commit with the release version and archives the candidate and its included tickets. Display the release tag and link to release history from those tickets. Leave subsequent tickets outside the candidate untouched.
- **Reject RC** closes the candidate as rejected and restores its member tickets to normal Manual test operations. Preserve their history and the rejected candidate's evidence. Do not create a release tag or automatically revert source changes.

Keep completed candidate boards accessible as read-only historical snapshots. Retain the complete decision-time state even if returned tickets are subsequently changed or tested again.

## Release reports

Publish both approved and rejected Markdown reports to one shared, dedicated branch in the application repository. Keep report commits separate from the testing branch, RC branch and tagged source revision.

- Approved releases use `canai_release_note_{releaseversion}.md`.
- Rejected candidates use `rejected_rc_{rc}.md`.

Generate both documents from the frozen decision-time snapshot using the same structure. Include the decision, date, candidate identity, branch, exact commit, release version where applicable, decision comment, warnings, final board totals and column membership, every included ticket and every test goal. Record the exact goal text, final result, AI evidence, human testing feedback and approvals, including explicit decisions for tickets without goals.

Preserve failed and untested results even when a human approves the release. Reserve approver identity for future board user management and exclude user-management implementation from this ticket.

Make publication and archival recoverable following interruption or uncertain Git operations. Retries must preserve earlier reports and avoid duplicate releases, conflicting tags or silently lost decisions.

## Repository considerations

The existing ReleaseStart, FileReleases and ReleaseMembership services already capture one active candidate and its members. ReleasePreparation currently deploys before acceptance, BoardReadiness requires both configured branches, and ReleaseReview distinguishes manual testing warnings from technical blockers. Adapt these existing boundaries, preserve historical compatibility and keep candidate-specific evidence independent of ordinary manual test responses.

Verify the new workflow with automated integration scenarios using fixture agents and Git doubles, browser checks against the supplied mockup, and full Maven verification for the cross-cutting workflow changes.

## Open questions

- Should RC-level AI testing include implementation tickets whose original AI tests setting was disabled, and Micro implementation tickets that currently have no implementation AI testing support?
- When RC testing discovers a regression, should Canai only record the failure for human investigation, or also offer a separate repair workflow? Any source correction would require a new candidate to test the changed revision.
- Should the existing release deployment hook run after human approval, or should deployment be left entirely to external automation responding to the approved release tag?