export const asset = /^(?:20\d\d\/(?:0[1-9]|1[0-2])\/)?CA-\d{6}-[A-Z2-9]{6}(?:-details\.html|\.html|-\d+-\d+\.png)$/;
export const finding = /^dream-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\.html$/;

function samePaths(paths, expected) {
  const remaining = new Set(expected);
  return remaining.size === expected.length && paths.every(path => remaining.delete(path))
    && remaining.size === 0;
}

// Automatic records remain anchors. Accepted findings and tickets have separate files.
export function validateCatalog({ articles, dreams, findings }, generated, json) {
  const files = [...generated.keys()].filter(path => asset.test(path) && !path.endsWith('.png')
    && !path.endsWith('-details.html'));
  const pages = [...generated.keys()].filter(path => finding.test(path));
  const accepted = [...findings.matchAll(/<h2>\s*<a href="([^"]+)">/g)].map(match => match[1]);
  const paths = JSON.parse(json).map(post => post.path);
  const links = [...articles.matchAll(/<h2>\s*<a href="([^"]+)">/g)].map(match => match[1]);
  const dreamId = /<li id="(dream-[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12})">/g;
  const anchors = [...dreams.matchAll(dreamId)].map(match => 'index.html#' + match[1]);
  if (!paths.length || (findings && !pages.length) || !samePaths(accepted, pages)
      || accepted.length !== (findings.match(/<li\b/g)?.length ?? 0)
      || (dreams && !anchors.length)
      || anchors.length !== (dreams.match(/<li\b/g)?.length ?? 0)
      || links.length !== (articles.match(/<li\b/g)?.length ?? 0)
      || !samePaths(links, files) || !samePaths(paths, [...files, ...pages, ...anchors])) {
    throw new Error('Generated articles, Dreaming anchors, catalog and index disagree');
  }
  return files;
}
