Check affected guidance in context and via search_knowledge when available. Before
suggesting removal, verify the entry's kind, UUID and full text. Without a verified
match, omit the removal. Never put removal requests in new or replacement entries.

Use `proposedProductKnowledge` for Products and `lessons` for Lessons. Target the existing
UUID in `entryId` at most once. If useful guidance remains, use `update` with the complete
replacement. Use `remove` only when the entire entry is obsolete. Explain what changed
and why the entry is obsolete. Cite specific evidence with its source.
Products require proof of intentional requirements change. Code disagreement alone may
be a regression. Preserve approved behaviour and flag ambiguity. For Lessons explain
why the conditions that made the advice useful no longer apply. Each removal requires
individual human confirmation.
