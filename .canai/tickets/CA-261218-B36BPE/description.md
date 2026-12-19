Expose one logically isolated MCP service per connected board. Allow agents to retrieve complete Product knowledge entries and Lessons using stable IDs, list the shared categories and search knowledge by text, category and kind. Agents must be able to discover categories outside those assigned to their current ticket.

Provide tools equivalent to get_product_knowledge, get_lesson, list_categories and search_knowledge. Search results should be bounded and include enough information to choose which entries to load, including ID, kind, summary, categories and available provenance.

Reuse the board catalog services and support reading a specific board knowledge revision so that an agent can retrieve the content referenced by its supplied context. Exclude pending, rejected and unmerged material. Preserve the distinction between approved Product knowledge and advisory Lessons.

Select a supported transport and authentication arrangement during design that works for Canai-managed Codex runs and repository-configured clients. Keep board selection isolated, connection details portable and credentials outside repository content. Expose no mutation tools or arbitrary filesystem access.

Depends on CA-261218-H2YSXB.