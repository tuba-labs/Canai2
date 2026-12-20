Reduce unnecessary testing during merges into the testing branch. Implementation already verifies the ticket changes. Merge verification should focus on risks introduced by combining those changes with the current testing branch.

## Repository instructions

Update the verification section of `AGENTS.md` to distinguish implementation, merge and release verification.

- Keep existing implementation verification requirements, including relevant manual integration tests.
- For a clean merge with no intervening testing changes, reuse successful implementation checks when their applicability can be established.
- When testing has advanced, compile the combined Java code and run relevant unit tests. Preserve the existing lightweight verification guidance for frontend-only changes.
- When resolving conflicts, run focused unit tests and affected automated integration scenarios as appropriate.
- Run `mvnw verify` when interactions between changes are broad or their impact is uncertain. Avoid running it routinely during merges.
- Skip manual integration tests (`*IT.java`, `manual-integration`) during merge unless explicitly requested.
- Retain full `mvnw verify` verification for release candidates.

A clean Git merge can still introduce compilation failures or behavioral incompatibilities. Account for that risk when selecting checks. If previous verification cannot be established, perform appropriate focused checks instead of assuming success.

## Merge prompts

Clarify the bundled `merge.md` and `merge-resume.md` prompts to direct agents toward verification proportionate to the combined changes. Encourage reuse of applicable verification evidence and avoidance of redundant expensive checks. On resume, reassess previous results against the current merge inputs. Report checks performed, reused evidence and remaining verification gaps in the existing response fields.

Keep both prompts technology-independent so they remain useful across repositories. Keep Maven-specific instructions in Canai's own engineering guide. Respect repository-specific verification requirements and explicit user requests.

## Scope

Preserve existing Git verification, conflict-resolution boundaries, build-conflict handling, implementation rework and release behavior. Leave Maven profiles, test classifications, execution contracts and workflow orchestration unchanged. No new verification tracking infrastructure is required.

The existing Maven configuration already excludes manual integration tests from `verify`. The improvement concerns when agents choose to run checks and how they avoid repeating work.