const number = n => n.toLocaleString("en-US");

function percentage(count, comparable) {
  if (!comparable) return null;
  const rate = 100 * count / comparable;
  if (rate > 0 && rate < .1) return "<0.1%";
  if (rate > 99.9 && rate < 100) return ">99.9%";
  return number(Math.round(rate * 10) / 10) + "%";
}

export function comparison({agreed, disagreed}) {
  const comparable = agreed + disagreed;
  return {comparable, approval: percentage(agreed, comparable),
    disagreement: percentage(disagreed, comparable)};
}

function appendRow(body, name, counts) {
  const row = body.insertRow();
  const heading = document.createElement("th");
  heading.scope = "row";
  heading.textContent = name;
  row.append(heading);
  const columns = body.parentElement.tHead.rows[0].cells;
  function add(count, rate) {
    const cell = row.insertCell();
    cell.dataset.label = columns[cell.cellIndex].textContent;
    cell.textContent = number(count);
    if (rate) {
      const span = document.createElement("span");
      span.textContent = " (" + rate + ")";
      cell.append(span);
    }
  }
  const {comparable, approval, disagreement} = comparison(counts);
  add(counts.agreed, approval);
  add(counts.disagreed, disagreement);
  add(comparable);
  add(counts.skipped);
  add(counts.alternatives);
}

export function recommendations(report) {
  const body = document.getElementById("recommendation-rows");
  const table = body.parentElement;
  const message = document.getElementById("recommendation-empty");
  body.replaceChildren();
  document.getElementById("recommendations").hidden = false;
  message.textContent = report ? "No comparable decisions in this period."
      : "Interview results unavailable. Press Refresh to retry.";
  message.hidden = report && (report.total.agreed > 0 || report.total.disagreed > 0);
  table.hidden = !report || (!message.hidden && !report.total.skipped && !report.total.alternatives);
  if (table.hidden) return;
  appendRow(body, "Board total", report.total);
  appendRow(body, "Investigation", report.investigation);
  appendRow(body, "Needs input", report.needsInput);
}
