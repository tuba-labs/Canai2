## Background

Ticket CA-261221-TDAT88 exposed a failure in automatic merge publication. Both the MERGE and MERGE_RESUME prompts succeeded. Canai verified merge commit `0893c1a` against testing revision `c100641`, but both publication attempts failed with `PUSH_FAILED`. Testing remained unchanged.

The implementation introduces a GitHub Actions workflow. At testing revision `c100641`, `BoardGitAccess` obtains publication credentials through `GitHubApp.authorizePublication`, which requests only Contents write permission. GitHub requires additional Workflows write permission for workflow changes. Canai already requests both permissions for homepage creation.

Missing Workflows permission is the leading explanation for this incident. The precise rejection remains unconfirmed because `GitRemote` discards the underlying Git error.

## Required changes

### GitHub publication permissions

Determine whether the verified changes being published affect GitHub Actions workflow files. Request repository-scoped Contents and Workflows write permissions when required. Retain the existing minimum permissions for ordinary publications. Reuse the existing GitHub App authorization infrastructure.

When the installation lacks the required permission, explain which permission must be granted or approved and how to retry afterwards.

### Actionable publication diagnostics

Preserve a safe, actionable explanation of Git publication failures. Distinguish recognized permission failures, branch protection restrictions, authentication failures, competing updates and transport failures where the available evidence permits. Retain a generic diagnostic for unknown failures.

Clearly communicate when a merge has already been verified and publication is the remaining problem. Preserve existing revision evidence and uncertainty about remote state. Never expose credentials, authentication headers, private paths, environment data or unrestricted Git output.

### Retry verified publication

When a user retries a publication failure, refresh the testing branch and inspect the saved merge checkpoint. If the source, target and verified result remain valid, retry publication directly without invoking MERGE or MERGE_RESUME again.

If testing already contains the verified result, confirm publication and complete the normal workflow without another push. If testing has advanced independently, follow the existing merge preparation and verification process against the new target.

Preserve dependency checks, branch validation, checkpoint ownership, concurrent-update protection, publication confirmation, diagnostic history, knowledge publication and normal handoff to manual testing. Repeated publication failures must remain recoverable without losing previous evidence.

## Scope and constraints

Keep publication under Canai's control. Do not grant the coding agent push access, introduce a manual merge requirement, weaken verification, overwrite competing changes or broadly elevate GitHub App permissions. Preserve existing SSH behavior, release approval rules, revert safeguards and automatic retry limits for competing testing updates.

Keep the devlog implementation itself outside this change. Cover the recovery behavior with offline fixtures and test doubles.