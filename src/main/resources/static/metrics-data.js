const number = n => n.toLocaleString("en-US");
export const stamp = t => new Date(t).toISOString().replace("T", " ").slice(0, 19);

export function readings(t) {
  const measured = n => t.samples ? number(n) : "Unavailable";
  return {
    "Total tokens": measured(t.input + t.output),
    "Input": measured(t.input),
    "Cached input": !t.knownCache ? "Unavailable"
        : number(t.cached) + (t.knownCache < t.samples ? " (partial)" : ""),
    "Output": measured(t.output)
  };
}

export function coverage({started, incomplete, totals: t}, from) {
  const notes = [];
  if (!t.samples) {
    notes.push(incomplete || t.missingTokens ? "Token measurements unavailable"
        : "No token measurements in this period");
  }
  if (incomplete || started == null || from < started || t.missingTokens) {
    notes.push("Partial history");
  }
  if (incomplete) notes.push("Some usage history is unavailable");
  notes.push(started == null ? "Tracking start unavailable" : "Tracking since " + stamp(started) + " UTC");
  if (t.missingTokens) notes.push(number(t.missingTokens)
      + (t.missingTokens === 1 ? " attempt" : " attempts") + " without token measurements");
  if (t.completionOnly) notes.push(number(t.completionOnly) + " reported only at completion");
  if (t.samples) {
    notes.push("Input includes cached tokens", "Blank intervals have no measurements");
  }
  return notes.join(" · ");
}

export function intervals({from, to, tokens: {intervalMs, trend}}) {
  const bars = [];
  for (let time = Math.floor(from / intervalMs) * intervalMs; time < to; time += intervalMs) {
    const t = trend[time];
    const range = stamp(Math.max(from, time)) + " – " + stamp(Math.min(to, time + intervalMs)) + " UTC";
    const detail = t?.samples ? Object.entries(readings(t)).map(([k, v]) => k + " " + v).join(" · ")
        : "No measurements";
    bars.push({
      total: t?.samples ? t.input + t.output : null,
      label: range + "\n" + detail + (t?.missingTokens ? " · Missing reports" : "")
    });
  }
  return bars;
}
