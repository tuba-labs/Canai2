Let users type `/addContext` before the first send to give the AI relevant board context without making it rediscover selected records.

- Open one picker for tickets, Product knowledge, Lessons, categories and previous investigations. Show mixed selections as removable labels above the composer. Preserve the draft and keep the command out of the message.
- Search cached data only. Prepare searchable text, including investigation messages, outside the search request. Never fall back to scanning files on a cache miss.
- Support full-text search, optional regular expressions and field-specific filters including category, status, date range and archive state where applicable.
- Reuse the board ticket filter and the shared Product knowledge and Lesson filter. Provide equivalent filtering for categories.
- On the first accepted send, capture context separately from the message. Reuse that snapshot on retry and avoid repeating it on follow-ups.
- Include the existing full ticket context for every selected ticket and the complete text of selected Product knowledge and Lessons directly in the prompt. Keep Lessons advisory.
- Include each selected category’s instructions and associated knowledge once, independently of Expertise.
- Allow any number of investigation references. Give the AI read-only access to retrieve relevant passages from those investigations on demand. Never fork a thread or inject its transcript automatically.
- Validate selections against the current board and preserve existing knowledge settings and private investigation boundaries.