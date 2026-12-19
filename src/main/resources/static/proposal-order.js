// Only unpublished suggestions have options. Their numbers already put prerequisites first.
export function proposalOrder(roots, options) {
  const included = new Set();
  function include(number) {
    if (included.has(number) || !options.has(number)) return;
    included.add(number);
    options.get(number).dependsOn.forEach(include);
  }
  roots.forEach(include);
  return [...included].sort((a, b) => a - b);
}
