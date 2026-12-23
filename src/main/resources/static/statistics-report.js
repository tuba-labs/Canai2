function readings(list) {
  return Array.from(list.querySelectorAll("div"), item =>
    item.querySelector("dt").textContent + ": " + item.querySelector("dd").textContent
  ).join("  |  ");
}

function cells(row) {
  const values = Array.from(row.cells, cell => cell.textContent.trim());
  const label = row.querySelector(".stat-label");
  if (label) values[0] = "  ".repeat(Number(row.dataset.depth)) + label.firstElementChild.textContent;
  return values;
}

function tableLines(table) {
  const rows = Array.from(table.rows).filter(row => !row.hidden);
  const values = rows.map(cells);
  const widths = values[0].map((header, index) => values.reduce((width, row) =>
    row.length === 1 ? width : Math.max(width, row[index].length), header.length));
  const rule = widths.map(width => "-".repeat(width)).join("  ");
  const lines = [];
  for (const [index, row] of rows.entries()) {
    if (row.classList.contains("stat-details")) {
      const list = row.querySelector("dl");
      const text = list ? readings(list) : row.querySelector("span").textContent;
      lines.push("  ".repeat(Number(row.previousElementSibling.dataset.depth) + 1)
          + "Execution details: " + text);
    } else if (row.classList.contains("stat-empty")) {
      lines.push(values[index][0]);
    } else {
      if (row.parentElement === table.tFoot) lines.push(rule);
      lines.push(values[index].map((value, column) =>
        column ? value.padStart(widths[column]) : value.padEnd(widths[column])).join("  "));
      if (index === 0) lines.push(rule);
    }
  }
  return lines;
}

export function statisticsReport(section) {
  const column = section.querySelector("[name=stat-column]:checked").parentElement.textContent.trim();
  const time = section.querySelector("#stat-filter").selectedOptions[0].textContent;
  return [
    "Ticket statistics · " + section.dataset.ticket,
    readings(section.querySelector(".stat-summary")),
    "Column: " + column + "  |  Time: " + time + "  |  Share of total elapsed time",
    "",
    ...tableLines(section.querySelector("#stat-table"))
  ].join("\n");
}
