An investigation generalized the removal of a redundant Title field into a design rule for every persisted field. Prevent similar suggestions by making the distinction between Product knowledge and Lessons explicit.

Update Investigation, Implementation, Implementation resume, Dreaming and Deep Dream, together with the MCP descriptions for `get_product_knowledge`, `get_lesson` and `search_knowledge`.

Keep the guidance brief and consistent across all five prompts.

- Product knowledge captures durable product behaviour, requirements and their rationale. Distinguish observed behaviour from confirmed intent.
- Lessons capture concrete, reusable engineering discoveries, techniques and pitfalls.
- Skip generic advice, incidental implementation choices and ticket summaries. Never generalize a specific decision into a broader requirement without supporting evidence. Suggest nothing when neither kind qualifies.

Keep the change small and direct. Preserve existing response contracts, review decisions, approval rules and knowledge workflows.