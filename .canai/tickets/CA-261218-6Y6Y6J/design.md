## Integration

Pinned `test` revision `8d5ff1075c5255213101568bc5cbfe06d4a4a3a2` contains Git publication and Board settings infrastructure but no MCP implementation.

Integrate after CA-261218-7E4A8B establishes managed Codex registration, CA-261218-3CK7MC adds ticket tools and CA-261218-B36BPE provides the authenticated knowledge service. Use the separate source checkout introduced by CA-261218-NNRK65. Keep board synchronization from CA-261218-H2YSXB independent.

## Codex connection

Adopt the canonical `canai` registration proposed by CA-261218-7E4A8B. Publish repository-root `.codex/config.toml` using [Codex project MCP configuration](https://developers.openai.com/codex/mcp/).

```toml
[mcp_servers.canai]
url = "http://127.0.0.1:8081/mcp/boards/canai"
bearer_token_env_var = "CANAI_MCP_TOKEN"
```

The example uses this board and Canai's default port. Define a shared connection descriptor with B36BPE containing the stable public board identifier and advertised Streamable HTTP endpoint. Resolve the configured listener port through that service. Permit loopback HTTP or an explicitly configured HTTPS origin. Reject credentials, query strings, fragments and ephemeral session addresses.

Independent clients trust the project, start Canai at the advertised endpoint and supply a short-lived, board-scoped read token through their process environment. B36BPE must provide authenticated local token issuance and renewal outside repository storage. Validate board scope on every request. Independent sessions read current published knowledge. Managed sessions retain their invocation-specific credentials and revision binding through the same server key.

Never publish token values, Git credentials, runtime paths or authentication headers. Confirm this proposed endpoint and credential contract with B36BPE during integration.

## Board settings

Add a board-only **Codex MCP** row immediately below deployment branch in `fragments/board-settings.html`. Follow the existing two-column layout, control widths and inline descriptions. Retain `boardBackLink` and the shared page gutter.

Show the saved branch, verified short revision and **Missing**, **Current** or **Requires attention**. Explain that **Install MCP configuration** commits and pushes `.codex/config.toml` to the saved testing branch. Include concise client trust and token setup guidance. Installation state describes repository content, independently of client authentication.

Use a separate form associated through the button's `form` attribute and a dedicated `POST /r/{id}/settings/mcp/install`. Validate `FormToken`. Keep ordinary settings submission and application defaults unchanged. Load status through a read-only inspection endpoint. Disable installation while branch edits remain unsaved, while publishing or when inspection fails. Present accessible inline results and corrective actions.

## Configuration editing

Add a Codex integration component backed by a TOML parser. Read the exact remote blob as UTF-8 without `LocalGitCommand` output trimming.

- Create the file when absent. Otherwise append only the missing server table, preserving existing bytes, comments, line endings and unrelated registrations.
- Treat a semantically matching enabled registration as current. Create no commit.
- Reject malformed TOML, incompatible table structures, conflicting or duplicate Canai registrations, unsafe paths and symbolic links. Explain the required manual correction.
- Reparse the candidate and verify every unrelated setting remains unchanged. Generate connection fields exclusively from the validated public descriptor.

## Publication and recovery

Introduce an application-level installation service and a narrow Git integration contract.

1. Resolve the registered board through `BoardBaseService` and saved branches through `BoardSettingsManager.loadBranches`. Reject missing or invalid testing targets, deployment, `canai-board` and the `canai/` ticket namespace. Recheck saved settings before publication under a lock shared with branch-setting changes.
2. Use `boards.remote(board)` and `GitPublication` to inspect and fetch the exact remote testing head. Bind the displayed branch and revision to the installation request. Reject stale submissions and request refreshed inspection.
3. Build a single-parent commit from that head using Git object plumbing and an isolated temporary index. Verify its parent, complete changed-path set, file mode and expected blob. Leave the source working tree, shared index and ticket workspaces untouched during preparation.
4. Extract reusable single-branch publication from `GitPublication.advance`. Acquire `boards.publicationRemote(board)` only when needed. Push the verified commit exclusively to `refs/heads/<testing>` using the existing atomic push and explicit [expected-head lease](https://git-scm.com/docs/git-push). Never create a missing branch, retry against a newer head automatically or publish tags.
5. Retain the verified candidate in a private local Git ref before pushing. After interruption, inspect the remote first. Recognize the candidate or a descendant retaining the expected configuration as published. Retry the same candidate only on explicit submission against its unchanged parent. Report divergence or unverifiable publication without overwriting work.
6. Confirm remote revision and configuration before clearing the checkpoint. Reuse `GitTestingCheckout` locking and protected fast-forward logic. Surface successful publication with a separate checkout warning when local edits or divergence prevent refresh. Retrying refresh must never create another commit.

Report missing branches, changed settings, conflicting configuration, denied write access, branch protection and uncertain publication with actionable, credential-free messages. Normal release promotion carries the configuration forward.

## Verification

- Extend `BoardSettingsControllerTest` for board-only rendering, saved targets, all states, form isolation, invalid tokens, stale submissions and zero publication from GET or ordinary Save.
- Test TOML preservation, idempotence, malformed input, conflicting servers, credential exclusion and unsafe paths.
- Add targeted `GitMcpInstallationIT` methods using local bare remotes. Verify exact parent and single-file diff, concurrent advancement, denied pushes, interruption before and after remote acceptance, recovery without duplicate commits, dirty checkout preservation and unchanged deployment, board and ticket refs.
- Open a trusted independent fixture clone with an authenticated local MCP service. Verify discovery and actual knowledge and ticket reads through [Codex App Server](https://developers.openai.com/codex/app-server/), rejection of expired or wrong-board credentials and one registration in managed sessions.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check`, targeted new integration methods and affected `GitMergeIT` publication and refresh methods through `manual-integration`.

Design only. Checkout inspected and unchanged. Tests not run. Upstream MCP service and credential issuance remain integration dependencies.