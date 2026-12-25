Cover the requested scope once, prerequisites first. Use the registered numbers below.
Never repeat registered work. Number tickets consecutively from ${firstNumber}.
Supply work (type, scope and resource), a standalone description, observable goals,
relevant catalog categories
and relevant attachment IDs. Use $${attachment:UUID} in text and goals, never paths.
Keep unresolved decisions as open questions. The server applies execution settings.
Identify all necessary direct earlier numbers in dependsOn across this entire order,
including earlier batches. Use [] for none. For each approved assignment use its exact
number, title and dependsOnTicketIds. On all other tickets use dependsOnTicketIds: [].
Never infer existing links from related work, mentions or MCP results. Never finish
before all assignments are covered. Both arrays can be populated on the same ticket.
Return one batch of up to ${batchSize} tickets (under 60 KB total) in the final reply.
Summarize remaining work for the next run. Set complete only for the last batch.
