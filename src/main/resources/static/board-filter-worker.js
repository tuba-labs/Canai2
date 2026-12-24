// Keep expensive backtracking off the board's UI thread.
self.onmessage = ({ data: { pattern, cards } }) => {
  try {
    const regex = new RegExp(pattern, "i");
    const ids = matchingIds(cards, regex);
    const matches = cards.map(({ id, fields }) =>
      ids.has(id) || fields.some(field => regex.test(field)));
    self.postMessage({ matches });
  } catch (failure) {
    self.postMessage(failure instanceof SyntaxError
      ? { error: "Invalid regular expression.", invalidPattern: true }
      : { error: "Search unavailable." });
  }
};

function matchingIds(cards, regex) {
  const dependents = new Map();
  const matches = new Set();
  for (const { id, dependencies } of cards) {
    if (!id) continue;
    if (regex.test(id)) matches.add(id);
    for (const parent of dependencies) {
      if (!dependents.has(parent)) dependents.set(parent, []);
      dependents.get(parent).push(id);
      if (regex.test(parent)) matches.add(parent);
    }
  }
  // Set iteration visits newly added dependents once, even for overlapping chains.
  for (const id of matches) {
    for (const child of dependents.get(id) ?? []) matches.add(child);
  }
  return matches;
}
