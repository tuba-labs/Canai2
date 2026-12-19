export function element(tag, text = "", style = "") {
  const node = document.createElement(tag);
  node.textContent = text;
  node.className = style;
  return node;
}

export function button(label, action) {
  const control = element("button", label, "chat-text-button");
  control.type = "button";
  control.onclick = action;
  return control;
}

function check(parent, name, selected) {
  const label = element("label");
  const box = element("input");
  box.type = "checkbox";
  box.checked = selected;
  label.append(box, " " + name);
  parent.append(label);
  return box;
}

function field(parent, name, value, rows = 0) {
  const label = element("label", name);
  const input = element(rows ? "textarea" : "input");
  if (rows) input.rows = rows;
  else input.type = "text";
  input.value = value;
  label.append(input);
  parent.append(label);
  return input;
}

export function review(turn, files, board, post, editable) {
  const area = element("section", "", "ticket-proposals");
  area.append(element("strong", "Ticket suggestions"));
  const selections = [];
  const rows = new Map();
  const titleOf = n => n + ". " + (rows.get(n)?.title.value || turn.proposals[n - 1].title);
  if (turn.pending?.length) {
    area.append(element("p", "Creation interrupted. Resume the saved review to unlock all tickets."));
    for (const item of turn.pending) {
      area.append(element("span", item.number + ". " + item.title + " · Depends on "
        + (item.dependsOn.join(", ") || "none")));
    }
    if (editable) {
      const resume = button("Resume Create tickets", async () => {
        resume.disabled = true;
        if (!await post("promote", { turn: turn.id, selected: turn.pending })) resume.disabled = false;
      });
      area.append(resume);
    }
    return area;
  }
  turn.proposals.forEach((draft, index) => {
    const number = index + 1;
    const saved = turn.promotions.find(p => p.number === number);
    if (saved) {
      const link = element("a", titleOf(number) + " · " + saved.ticketId);
      link.href = "/r/" + board + "/tickets/" + saved.ticketId;
      area.append(link);
      return;
    }
    if (!editable) {
      area.append(element("span", number + ". " + draft.title));
      return;
    }
    const block = element("fieldset");
    const legend = element("legend");
    const box = check(legend, number + ". " + draft.title, true);
    block.append(legend);
    const links = element("div", "", "settings-row");
    links.append(element("span", "Depends on", "settings-label"));
    const choices = element("div", "", "settings-control");
    links.append(choices);
    if (!index) choices.append(element("span", "None · first proposal", "chat-info"));
    const edges = turn.proposals.slice(0, index).map((_, position) => {
      const target = position + 1;
      const input = check(choices, titleOf(target), draft.dependsOn.includes(target));
      const receipt = turn.promotions.find(item => item.number === target);
      if (receipt) {
        const link = element("a", receipt.ticketId);
        link.href = "/r/" + board + "/tickets/" + receipt.ticketId;
        choices.append(link);
      }
      return { target, input };
    });
    const warning = element("div", "", "field-error");
    warning.setAttribute("role", "status");
    choices.append(warning);
    block.append(links);
    const title = field(block, "Title", draft.title);
    const text = field(block, "Description", draft.text, 5);
    const goals = field(block, "Testable goals · one per line", draft.proposedTestableGoals.join("\n"), 3);
    const categories = field(block, "Memory categories · comma separated", draft.categories.join(", "));
    const copies = files.map(file => [file.id, check(block, file.name, draft.attachmentIds.includes(file.id))]);
    const model = engine => engine.model || engine.harness;
    block.append(element("span", "Design · " + model(draft.designEngine) + " / Implementation · "
      + model(draft.implementationEngine), "chat-info"));
    rows.set(number, { title, box, edges, warning });
    selections.push(() => box.checked ? [{
      dependsOn: edges.filter(edge => edge.input.checked).map(edge => edge.target),
      number, title: title.value.trim(), text: text.value,
      goals: goals.value.split("\n").map(s => s.trim()).filter(Boolean),
      categories: categories.value.split(",").map(s => s.trim()).filter(Boolean),
      attachmentIds: copies.filter(([, choice]) => choice.checked).map(([id]) => id)
    }] : []);
    area.append(block);
  });
  if (selections.length) {
    const submit = button("Create selected in To do", async () => {
      submit.disabled = true;
      const selected = selections.flatMap(read => read());
      if (!await post("promote", { turn: turn.id, selected })) submit.disabled = false;
    });
    submit.className = "primary-action";
    const validate = () => {
      let valid = [...rows.values()].some(row => row.box.checked);
      for (const [number, row] of rows) {
        row.warning.replaceChildren();
        for (const { target, input } of row.edges) {
          input.nextSibling.textContent = " " + titleOf(target);
          const prerequisite = rows.get(target);
          if (row.box.checked && input.checked && prerequisite && !prerequisite.box.checked) {
            valid = false;
            row.warning.append(element("p", titleOf(number) + " requires " + titleOf(target)
              + ". Include it or clear this link."), button("Include prerequisite", () => {
              prerequisite.box.checked = true;
              validate();
            }));
          }
        }
      }
      submit.disabled = !valid;
    };
    area.addEventListener("input", validate);
    validate();
    area.append(submit);
  }
  return area;
}

let bundle;
let diagramId = 0;

function mermaid() {
  if (!bundle) bundle = new Promise((resolve, reject) => {
    const script = document.createElement("script");
    script.src = "/webjars/mermaid/12.3.0/dist/mermaid.min.js";
    script.onerror = reject;
    script.onload = () => {
      window.mermaid.initialize({ startOnLoad: false, securityLevel: "strict", htmlLabels: false });
      resolve(window.mermaid);
    };
    document.head.append(script);
  });
  return bundle;
}

export async function diagrams(history) {
  for (const code of history.querySelectorAll("pre > code.language-mermaid")) {
    try {
      const api = await mermaid();
      if (!code.isConnected) return;
      const { svg } = await api.render("diagram-" + (++diagramId), code.textContent);
      const image = new Image();
      image.alt = code.textContent;
      image.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg);
      code.parentElement.replaceWith(image);
    } catch {
      // Keep the code block when a diagram is incomplete or invalid.
    }
  }
}
