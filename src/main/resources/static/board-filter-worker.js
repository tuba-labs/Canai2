// Keep expensive backtracking off the board's UI thread.
self.onmessage = ({ data: { pattern, tickets } }) => {
  try {
    const regex = new RegExp(pattern, "i");
    self.postMessage({ matches: tickets.map(fields => fields.some(field => regex.test(field))) });
  } catch {
    self.postMessage({ error: "Invalid regular expression." });
  }
};
