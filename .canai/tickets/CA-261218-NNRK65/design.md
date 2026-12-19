# Separate source and board checkouts

Verified workspace HEAD and ticket base at `8d5ff1075c5255213101568bc5cbfe06d4a4a3a2`. Current testing and deployment branches are `test` and `deploy`.

## Checkout ownership

- Extend `BoardFolders`, `BoardBaseStore` and `BoardBaseService` with explicit `sourceCheckoutDirectory` and `boardCheckoutDirectory` accessors. Preserve `localFolder` and existing custom source paths. Default layout is `boards/{id}/checkout` for source and `boards/{id}/board` for board data.
- Persist an optional relative `boardFolder` in `BoardBaseDbo`. Allocate a distinct sibling when a custom source folder already occupies `board`. Reject traversal, overlapping paths, symbolic links and unrelated occupied destinations.
- Use independent Git repositories with separate indexes, refs and object stores. Keep registration settings and stage hooks in their existing locations.

## Provisioning and recovery

1. Extend `GitCheckout` and its CLI implementation through `BoardGitAccess`. Stage both checkouts before publishing a new registration through the existing directory move.
2. Query the exact remote `refs/heads/canai-board`. When present, fetch only that branch into the board repository, check it out and verify the fetched commit. Distinguish confirmed absence from authentication, transport and malformed-response failures.
3. When absent, initialize `canai-board` with an empty parentless commit using the repository's object format. Keep initialization local. Remote publication belongs to CA-261218-H2YSXB. Preserve SSH handling and repository-scoped GitHub App read access. Connection requires no publication token.
4. For legacy registrations, serialize provisioning per board. Preserve the source repository, stage the missing sibling, verify it, then publish its location atomically. Recover an interrupted registration update by validating the existing sibling before adoption.
5. On restart, validate repository identity and checked-out branch locally. Reuse valid checkouts, including uncommitted changes and unpublished commits. Never reset, clean or replace existing data. Report missing previously registered checkouts, divergent state and invalid destinations through `BoardReadiness` and Problems. Reuse **Check branches** for retry. Isolate failures to the affected board.

## Source workflow

- Reserve `canai-board` in `BoardBranches` and application branch validation used by `GitBranchCli`, `MergeRefs` and `ReleaseCandidate`. Reject invalid saves before persistence and block invalid legacy settings with an actionable diagnostic.
- Reuse `GitTestingCheckout` locking and protected fast-forward checks when selecting the saved testing branch after configuration or startup. Preserve existing unconfigured-board behavior. Keep worker fetches independent of working-tree updates.
- Route readiness, ticket refs, workspace creation, investigation execution, merges, reverts, releases and publication exclusively through source. Preserve `runs/{board}/{ticket}/workspace`, `refs/canai/bases/*` and workspace `refs/canai/base`.

## Integration dependencies

CA-261218-EZYU3R depends directly on this ticket and owns ticket migration, attachment resolution and prompt checkout changes. CA-261218-CSZMUS owns memory migration. Until those migrations land, retain existing storage and `operation.boardCheckout` behavior so referenced files remain readable. Leave prompt overrides, investigation storage and unrelated settings unchanged. CA-261218-6Y6Y6J must use the source accessor for MCP configuration publication.

## Verification

- Extend registration, settings, connection and readiness unit tests, including Git doubles and demo fixtures. Cover custom paths, legacy recovery, rejected reserved branches, authentication boundaries and retry after failure.
- Add local Git integration coverage for absent and populated board branches, unrelated roots, exact content preservation, repeated startup, dirty checkouts and failed provisioning. Verify source refs and files remain unchanged by board operations.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted manual-integration methods in `GitRemoteIT`, `GitMergeIT`, `GitTicketWorkspaceIT` and the new checkout tests. Verify fresh tickets use the latest fetched testing commit, resumed tickets retain their base, and merge and release publication leave board history untouched.

Design only. No files changed or tests executed.