In 83 compatibility reviews, MCP input validation rejected `search_knowledge` requests for more than 50 results before the search ran. Agents recovered by retrying with smaller limits.

Align the MCP input schema, argument handling and implementation so otherwise valid positive `limit` values above 50 reach the handler. Cap the effective page size at 50 entries. When more matches remain, set `nextOffset` to the current offset plus the number of entries actually returned, not the requested limit.

Preserve existing valid calls, the default page size, filters, deterministic ordering, revision pinning and response fields. Continue to reject invalid values, including negative offsets and nonpositive limits. Keep other MCP tools unchanged.

Explain the page-size cap and how to continue with `nextOffset` in the tool description and relevant agent guidance. Verify pagination through the exposed MCP tool contract, including managed clients.