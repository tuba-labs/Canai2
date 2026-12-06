export function offsetAtDrop(field, x, y) {
  const rect = field.getBoundingClientRect();
  if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) {
    return field.selectionStart;
  }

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
    if (point?.offsetNode === mirror.firstChild) {
      return Math.min(point.offset, field.value.length);
    }
    const range = document.caretRangeFromPoint?.(x, y);
    return range?.startContainer === mirror.firstChild
      ? Math.min(range.startOffset, field.value.length) : field.selectionStart;
  } finally {
    mirror.remove();
  }
}
