## Purpose

Eliminate the separate merge stage for implementation tickets. Let the implementation agent complete integration into the configured testing branch while it still has the context of the changes, verification and intended behaviour.

Canai currently serializes the entire merge operation per board, including agent execution, compilation and testing. Waiting workers can occupy execution slots. Recorded merge queue waits exceeded 34 minutes, and seven of the eight most recent merged tickets encountered an advanced testing branch.

Parallel implementation already creates potential conflicts. Agents should handle those conflicts as part of completing their work. Avoid reconstructing implementation context in a separate agent invocation.

## Workflow

- Change the ordinary workflow to Implementation → Manual test, including corrections following human testing.
- Keep each implementation in its isolated ticket checkout. Allow all configured implementation workers to integrate concurrently.
- Have the implementation agent obtain the latest testing revision, incorporate intervening changes, resolve conflicts, verify the combined result and initiate publication before reporting completion.
- Allow necessary integration corrections to production code, tests and fixtures outside Git's conflicted files. Preserve unrelated changes, ticket scope and existing test coverage.
- Remove the board-wide merge queue and the corresponding managed-agent admission restriction for implementation work. Avoid holding shared locks throughout agent execution, compilation or testing. Retain per-ticket ownership and short synchronization where required for shared state and publication.
- Eliminate the routine separate merge invocation and merge engine selection for implementation tickets. Update progress, timing, settings and workflow displays accordingly.

## Agent permissions and publication

Update actual agent permissions alongside the prompts. Implementation agents must be able to refresh testing, perform Git integration, create commits and publish the completed result to the configured testing branch without human intervention. Apply the required capabilities consistently to local and managed execution, retries, resumed work and corrections.

Determine whether direct Git access or a narrowly scoped Canai operation best provides these capabilities. The implementation agent must be able to complete the publication cycle within its execution. Preserve GitHub App and SSH support, including appropriate workflow modification permissions.

Keep publication restricted to the intended repository and testing branch. Preserve deployment approval, release tags, protected board data and unrelated branches. Avoid unrestricted agent access, unnecessary permissions and credential exposure. Leave unrelated read-only agent roles unchanged.

## Concurrent updates and recovery

Publish atomically against the expected testing revision. If another ticket publishes first, refresh testing, incorporate its changes, reassess verification and retry automatically. Preserve the completed implementation throughout. Ordinary concurrent updates must not require human intervention or cause another ticket's changes to be overwritten.

Reuse successful verification covering unchanged content. Run focused additional checks for intervening changes and conflict resolutions according to repository requirements. Avoid repeating full verification solely because testing advanced.

Reconcile publication errors against actual remote history. A reported push failure followed by confirmation that testing already contains the verified result must complete normally. The incident involving commit `0f4439fa` demonstrated this failure despite matching expected and observed revisions.

Retain durable checkpoints and recover interrupted or uncertain publication without repeating completed implementation or duplicating publication. Surface actionable diagnostics for genuine failures and unresolved decisions.

## Prompts and compatibility

Audit and update every affected prompt, including implementation, implementation resume, Micro implementation, merge and merge resume, correction, repair, recovery and advisory instructions. Remove contradictory restrictions on integration and publication. Update shared instructions, operation context, response contracts, validation, placeholder documentation, examples and repository guidance. Ensure rendered prompts accurately describe the permissions available at execution time.

Preserve prompt override inheritance and upgrade review, historical exchanges and compatibility with existing tickets already awaiting merge or publication. Retire obsolete merge prompts from ordinary execution while supporting any remaining legitimate uses.

Keep Micro's cosmetic verification policy and single-invocation happy path. Handle advanced testing revisions without restoring the serialized merge bottleneck. Preserve implementation reports, knowledge publication, dependency checks, manual testing hooks, tested revisions, cancellation, revert history and release behaviour.

Deployment, release approval and unrelated maintenance workflows are outside this change.