export function insertAtDrop(field, text, x, y) {
  const start = offsetAt(field, x, y) ?? field.selectionStart;
  field.setRangeText(text, start, start, "end");
  field.focus();
  field.dispatchEvent(new Event("input", { bubbles: true }));
}

function offsetAt(field, x, y) {
  const rect = field.getBoundingClientRect();
  if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) return null;

  // Textarea contents are not DOM text nodes, so measure an equivalent text box.
  const mirror = document.createElement("div");
  const computed = getComputedStyle(field);
  for (const property of ["font", "lineHeight", "letterSpacing", "wordSpacing", "tabSize",
    "padding", "direction", "textAlign"]) {
    mirror.style[property] = computed[property];
  }
  Object.assign(mirror.style, {
    position: "fixed", zIndex: "2147483647", opacity: "0", overflow: "hidden",
    left: rect.left + field.clientLeft + "px", top: rect.top + field.clientTop + "px",
    width: field.clientWidth + "px", height: field.clientHeight + "px",
    boxSizing: "border-box", whiteSpace: field.wrap === "off" ? "pre" : "pre-wrap",
    overflowWrap: "break-word"
  });
  mirror.textContent = field.value + "\u200b";
  document.body.append(mirror);
  try {
    mirror.scrollTop = field.scrollTop;
    mirror.scrollLeft = field.scrollLeft;
    const point = document.caretPositionFromPoint?.(x, y);
    const range = point ? null : document.caretRangeFromPoint?.(x, y);
    const node = point?.offsetNode ?? range?.startContainer;
    const offset = point?.offset ?? range?.startOffset;
    return node === mirror.firstChild ? Math.min(offset, field.value.length) : null;
  } finally {
    mirror.remove();
  }
}
