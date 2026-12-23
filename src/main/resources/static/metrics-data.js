const number = new Intl.NumberFormat("en-US", { maximumFractionDigits: 1 });
const format = value => Number.isFinite(value) ? number.format(value) : "—";
const percent = (value, capacity) => Number.isFinite(value) && capacity > 0
  ? value * 100 / capacity : null;

export function formatUptime(seconds) {
  if (!Number.isFinite(seconds)) return "—";
  const minutes = Math.floor(seconds / 60);
  const hours = Math.floor(minutes / 60);
  const days = Math.floor(hours / 24);
  const parts = [];
  const unit = value => String(value).padStart(parts.length ? 2 : 1, "0");
  if (days) parts.push(`${days}d`);
  if (hours) parts.push(`${unit(hours % 24)}h`);
  if (minutes) parts.push(`${unit(minutes % 60)}m`);
  parts.push(`${unit(seconds % 60)}s`);
  return parts.join(" ");
}

export function measurement({ timestamp, machine, tokens, running, leases }) {
  const { cores, processors, usedGb, totalGb } = machine;
  const cached = tokens?.cachedInputTokens;
  return {
    timestamp, processors, totalGb, running,
    cpu: cores, cpuPercent: percent(cores, processors),
    memory: usedGb, memoryPercent: percent(usedGb, totalGb),
    leases: leases.occupied, capacity: leases.capacity, waiting: leases.waiting,
    tokens: tokens ? tokens.inputTokens + tokens.outputTokens : null,
    uncached: cached == null ? null : tokens.inputTokens - cached,
    cached, output: tokens?.outputTokens
  };
}

export function mergeHistory(history, { samples, size }) {
  // A missing cursor (including after a restart) returns the entire retained history.
  return size ? history.concat(samples.map(measurement)).slice(-size) : [];
}

function maximum(samples, field) {
  return samples.reduce((best, sample) => Number.isFinite(sample[field])
    && (!best || sample[field] > best[field]) ? sample : best, null);
}

export function timeWindow(history, now, minutes) {
  const start = now - minutes * 60_000;
  const samples = history.filter(s => s.timestamp > start && s.timestamp <= now);
  const peak = {};
  for (const key of ["cpu", "memory", "running", "leases", "waiting", "tokens"]) {
    peak[key] = maximum(samples, key);
  }
  return { start, now, samples, current: samples.at(-1), peak };
}

function usage(value, unit, share) {
  return Number.isFinite(share) ? `${format(value)} ${unit} · ${format(share)}%` : "—";
}

export function readings(sample) {
  const s = sample ?? {};
  return {
    processors: s.processors
      ? `${format(s.processors)} logical ${s.processors === 1 ? "core" : "cores"}` : "",
    totalGb: s.totalGb ? `${format(s.totalGb)} GB` : "",
    cpu: usage(s.cpu, s.cpu === 1 ? "core" : "cores", s.cpuPercent),
    memory: usage(s.memory, "GB", s.memoryPercent),
    running: format(s.running),
    leases: sample ? `${format(s.leases)} / ${format(s.capacity)}` : "—",
    waiting: format(s.waiting),
    tokens: format(s.tokens),
    uncached: format(s.uncached),
    cached: format(s.cached),
    output: format(s.output)
  };
}

export function summary({ current, peak }) {
  const highest = readings(peak.tokens);
  for (const key of ["cpu", "memory", "running", "leases", "waiting"]) {
    highest[key] = readings(peak[key])[key];
  }
  return { current: readings(current), peak: highest };
}

export function position({ start, now }, timestamp) {
  return (timestamp - start) / (now - start);
}

export function series(window, key, ceiling) {
  let trace = "";
  let area = "";
  let last;
  let lastX;
  for (const sample of window.samples) {
    if (!Number.isFinite(sample[key])) {
      last = null;
      continue;
    }
    const x = (1000 * position(window, sample.timestamp)).toFixed(2);
    const y = (100 - 100 * sample[key] / ceiling).toFixed(2);
    if (!last || sample.timestamp - last.timestamp > 7500) {
      // A round line cap also makes an isolated reading visible.
      trace += `M${x} ${y}l0 0`;
      if (area) area += `L${lastX} 100Z`;
      area += `M${x} 100`;
    } else {
      trace += `L${x} ${y}`;
    }
    area += `L${x} ${y}`;
    last = sample;
    lastX = x;
  }
  if (area) area += `L${lastX} 100Z`;
  return { trace, area };
}
