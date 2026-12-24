Canai uses AI to check repository instructions and documentation for conflicts with approved Product knowledge. It displays warnings under Problems → Repository instruction compatibility. `InstructionReview` keeps assessments in memory and clears them when runtime ownership changes, so a restart can repeat the same AI work.

In 48 hours, 125 checks consumed 10 hours 11 minutes of combined AI execution time. Of the 52 checks that ended without a response, 50 ended within ten seconds of a replacement application starting.

Persist the latest completed assessment separately for each board, including warnings and the evidence needed to validate reuse. Extend `ReviewScope` and the existing input comparisons to validate saved assessments against the current repository, testing branch, design engine, applicable approved Product knowledge, monitored instruction and documentation files, and assessment criteria.

Reuse a valid assessment after a restart when these inputs are unchanged, even if an unrelated commit has advanced the testing branch. Run fresh discovery when relevant inputs or assessment criteria change. Fall back safely to fresh discovery if the saved assessment is missing, incompatible or invalid.

Preserve automatic scheduling, but avoid immediately retrying interrupted discovery during successive application handovers. The existing `Run now` action must still perform fresh discovery even when a reusable assessment exists.

Record confirmed restart interruptions separately from genuine AI failures. Never treat an incomplete assessment as successful or let it replace a completed one.

Keep compatibility discovery read-only and preserve the ability to inspect warnings and supporting evidence. Detailed knowledge migration remains a separate, explicitly requested operation subject to existing freshness checks and human approval before publication.