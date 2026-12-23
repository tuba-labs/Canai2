On the Canai board, `/settings` took 2.2 seconds while the separate `/settings/mcp?cached=true` request took 9 ms. Even opening the General tab currently triggers filesystem checks for every active ticket to find the active Code health review.

- Use `BoardTicketManager.display(board)` for the Code health status lookup, as `JobRows` does for Dreaming.
- Preserve the review link, progress and available actions for each review state.
- Keep live ticket checks for starting, resuming and scheduling reviews. These operations also use `HealthReviews.active`.
- Leave the separate Codex MCP status check and cache lifetimes unchanged.