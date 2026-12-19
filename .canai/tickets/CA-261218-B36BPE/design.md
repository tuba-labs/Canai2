## Integration dependencies

Pinned `test` revision `8d5ff1075c5255213101568bc5cbfe06d4a4a3a2` contains filename-based memories and no MCP server. Integrate after CA-261218-H2YSXB supplies consistent board checkpoints. Reuse separate board storage from CA-261218-NNRK65 and CA-261218-EZYU3R, stable Product knowledge IDs from CA-261218-CSZMUS, Lessons and shared categories from CA-261218-CX74H6, and publication eligibility from CA-261218-8YWVQV.

## Transport and authentication

Use the [Java MCP SDK](https://github.com/modelcontextprotocol/java-sdk) with Jackson 2 and stateless [Streamable HTTP](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports). Register a servlet under `http.mcp` on existing Jetty. Route each authenticated connection to its board-scoped tool registry.

Expose a shared connection descriptor using the registered board ID and configured listener port. Support the following [Codex configuration](https://developers.openai.com/codex/config-reference/) for this board.

```toml
[mcp_servers.canai]
url = "http://127.0.0.1:8081/mcp/boards/canai"
bearer_token_env_var = "CANAI_MCP_TOKEN"
```

- Restrict MCP traffic to direct loopback connections. Validate Host and Origin. Reject forwarded requests and unauthorized board routes before catalog access.
- Issue random, expiring, read-only bearer credentials bound to one registration and optional knowledge revision. Validate every request. Revoke on run completion, expiry, disconnection or restart.
- Provide an application connection provider for managed runs. For independent clients, supply a local launcher helper using the existing `StopCanai.java` [same-user JMX attachment pattern](https://docs.oracle.com/en/java/javase/21/management/monitoring-and-management-using-jmx-technology.html). Restrict issuance to local administration. Launch Codex with the credential in its process environment and obtain a fresh credential when restarting the session.
- Keep secrets outside repository files, URLs, arguments, prompts, history and logs. Return indistinguishable authorization failures for inaccessible boards.

CA-261218-3CK7MC extends the tool registry. CA-261218-7E4A8B owns managed registration, CA-261218-6Y6Y6J repository installation and CA-261218-ULYEVP prompt references.

## Revision-aware catalog

Add a board-scoped read service assembled through `app.board.data`. Capture one immutable, validated local `canai-board` checkpoint per request. Return its full commit ID as `revision`. Accept an optional revision on every tool and enforce credential-bound `contextRevision` when present.

Resolve only full commit IDs belonging to the authorized board's checkpoint history. Read historical blobs through a narrow Git contract without changing checkout or index. Preserve exact UTF-8 bodies. Reuse catalog readers, category normalization and publication rules. Cache immutable snapshots by board and commit. Return an explicit unavailable-revision error without substituting newer content.

Include approved Product knowledge and published advisory Lessons only. Exclude staging, pending and rejected proposals, superseded attempts and unmerged changes from lookups, search and category discovery.

## Tool contract

| Tool | Behaviour |
|---|---|
| `get_product_knowledge` | Resolve a stable UUID and return complete approved content, title, summary, categories, fact classification and available provenance. |
| `get_lesson` | Resolve a stable UUID and return complete advisory content, summary, categories and available provenance. |
| `list_categories` | Return the sorted shared catalog, including explicit empty categories and categories outside the current ticket. |
| `search_knowledge` | Combine optional case-insensitive literal text, normalized category and kind filters using AND. Search titles, summaries and bodies across the board. |

Return search summaries with ID, kind, categories and available originating ticket, exchange, source commit, verified merge and revert evidence. Sort by kind and ID. Default to 20 results, maximum 100. Bind continuation cursors to board, revision and filters. Support explicit continuation for oversized content without silent truncation.

Use closed input schemas, read-only annotations and allowlisted response fields. Reject unknown tools, unexpected parameters, paths and Git expressions. Return controlled invalid-input, missing-entry and unavailable responses. Expose no mutation, filesystem or command execution capability.

## Verification

- Exercise initialization, discovery and all four tools through an authenticated MCP client against local fixtures.
- Verify complete Unicode content, stable IDs after edits, provenance, combined filters, cross-category discovery, pagination and explicit empty categories.
- Capture revision A, edit and publish B, then retrieve A through a pinned connection. Cover unavailable revisions and concurrent refresh.
- Seed unpublished and rejected material, overlapping IDs on two boards, expired credentials and malformed requests. Assert isolation, credential-free diagnostics and unchanged files, refs and activity timestamps.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted new MCP and historical Git integration methods through `manual-integration`. Exercise restart draining with `PowerShellDeploymentIT#waitsForWorkAndDeploysTheRevisionPublishedDuringDrain`.

Design only. Checkout unchanged. Tests not run. Upstream catalog and checkpoint services remain integration dependencies.