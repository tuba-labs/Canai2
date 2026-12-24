import { searchCards } from "./board-filter.js";

const bodyFields = {
  ticket: "description", category: "instructions", investigation: "messages",
  product: "body", lesson: "body"
};

function card(row, field) {
  const ticket = row.kind === "ticket";
  const id = ticket && (!field || field === "id") ? row.id : undefined;
  const fields = [];
  if (!field || field === "title") fields.push(row.title);
  if (!field || field === bodyFields[row.kind]) fields.push(...row.body);
  if (!field && ticket) fields.push(...row.categories);
  return { id, dependencies: row.dependencies, fields };
}

function eligible(row, filters) {
  return (!filters.source || row.kind === filters.source)
    && (!filters.category || row.keys.includes(filters.category))
    && (!filters.status || row.status === filters.status)
    && (!filters.archive || String(row.archived) === filters.archive)
    && (!filters.from || row.created && row.created >= filters.from)
    && (!filters.through || row.created && row.created <= filters.through);
}

export async function filterContext(rows, filters, signal) {
  if (filters.from && filters.through && filters.from > filters.through) {
    return { field: "through", error: "Choose an end date on or after the start date." };
  }
  const query = filters.query.trim();
  // Resolve dependencies across the whole graph before intersecting other filters.
  const cards = rows.map(row => card(row, filters.field));
  let matches;
  if (query || filters.regex) {
    const pattern = filters.regex ? query : query.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const result = await searchCards(pattern, cards, signal);
    if (result?.invalidPattern) return { field: "query", error: result.error };
    if (!result || result.error) return result;
    matches = result.matches;
  }
  return { rows: rows.filter((row, i) => eligible(row, filters)
    && (matches ? matches[i] : cards[i].id || cards[i].fields.length)) };
}
