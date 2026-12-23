// Assemble a Git tree from two fetched commits. Never check out or run code from either input.
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { latestPost, logSections, render } from './latest.mjs';

const [site, blog] = process.argv.slice(2);
const oid = /^[a-f0-9]{40}$/;
if (!oid.test(site) || !oid.test(blog)) throw new Error('Expected gh-pages and canai-blog SHAs');

function git(args, input) {
  return execFileSync('git', args, { input, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
}

const read = (revision, path) => git(['cat-file', 'blob', revision + ':' + path]);
const store = text => git(['hash-object', '-w', '--stdin'], text).trim();

function entries(commit) {
  const paths = new Map();
  for (const row of git(['ls-tree', '-rtz', commit]).split('\0')) {
    if (!row) continue;
    const [mode, type, hash] = row.slice(0, row.indexOf('\t')).split(' ');
    paths.set(row.slice(row.indexOf('\t') + 1), { mode, type, hash });
  }
  return paths;
}

// The former direct publisher also recorded this pair. Guard owner edits to generated paths.
const prefix = 'Publish project website from canai-blog ';
const [previous, source] = git(['log', '--first-parent', '-1', '--format=%H %s', '-E',
  '--grep=^' + prefix + '[0-9a-f]{40}$', site]).trim().replace(prefix, '').split(' ');
if (!oid.test(source)) throw new Error('Missing previous website publication');
git(['merge-base', '--is-ancestor', source, blog]);
const baseline = entries(previous);
const current = entries(site);
const generated = entries(blog);
const changes = [];

function stage(path, hash, owned = false) {
  const file = current.get(path);
  for (let parent = path; parent.includes('/');) {
    parent = parent.slice(0, parent.lastIndexOf('/'));
    if (current.has(parent) && current.get(parent).type !== 'tree') {
      throw new Error('Blocked website directory: ' + parent);
    }
  }
  if (file && file.mode !== '100644') throw new Error('Unexpected website entry: ' + path);
  if (file?.hash === hash) return;
  if (owned && file?.hash !== baseline.get(path)?.hash) {
    throw new Error('Review remote edits to ' + path);
  }
  changes.push('100644 ' + hash + '\t' + path + '\0');
}

// Matrix links to site-root copies. Their index is the project homepage.
function rootCopy(path, hash) {
  if (!path.endsWith('.html')) return hash;
  const prefix = path.includes('/') ? '../../' : '';
  const html = read(blog, path);
  const linked = html.replaceAll('<a href="' + prefix + 'index.html">',
    '<a href="' + prefix + 'devblog/">');
  return linked === html ? hash : store(linked);
}

const asset = /^(?:20\d\d\/(?:0[1-9]|1[0-2])\/)?CA-\d{6}-[A-Z2-9]{6}(?:-details\.html|\.html|-\d+-\d+\.png)$/;
const finding = /^dream-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\.html$/;
for (const [path, file] of generated) {
  if (file.type === 'tree') continue;
  // Only the push trigger belongs to the blog branch. Never publish it as website content.
  if (path === '.github/workflows/publish-devblog.yml' && file.mode === '100644') continue;
  if (file.mode !== '100644' || !(asset.test(path) || finding.test(path)
      || ['.nojekyll', 'index.html', 'articles.json', 'blog.css'].includes(path))) {
    throw new Error('Unexpected generated file: ' + path);
  }
  if (path === '.nojekyll' || path === 'index.html') continue;
  stage('devblog/' + path, file.hash, true);
  if (path !== 'articles.json') stage(path, rootCopy(path, file.hash), true);
}
if (!generated.has('blog.css') || !generated.has('articles.json')) {
  throw new Error('Incomplete generated site');
}

function samePaths(paths, expected) {
  const remaining = new Set(expected);
  return remaining.size === expected.length && paths.every(path => remaining.delete(path))
    && remaining.size === 0;
}

// Automatic records remain anchors. Accepted findings and tickets have separate files.
function validateCatalog({ articles, dreams, findings }, files) {
  const pages = [...generated.keys()].filter(path => finding.test(path));
  const accepted = [...findings.matchAll(/<h2>\s*<a href="([^"]+)">/g)].map(match => match[1]);
  const paths = JSON.parse(read(blog, 'articles.json')).map(post => post.path);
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
}

// Preserve owner content before, between and after the generated regions.
function updateLog(incoming) {
  const remote = read(site, 'devblog/index.html');
  const live = logSections(remote);
  const original = logSections(read(previous, 'devblog/index.html'));
  if (!articles.length && latestPost(original.articles)) {
    throw new Error('Refusing to clear published articles');
  }
  for (const section of ['articles', 'dreams', 'findings']) {
    if (live[section] !== original[section] && live[section] !== incoming[section]) {
      throw new Error('Review remote edits inside the development log: ' + section);
    }
  }
  const log = remote.replace(live.articles, () =>
    (live.dreams ? '' : incoming.dreams) + incoming.articles);
  const withDreams = live.dreams ? log.replace(live.dreams, () => incoming.dreams) : log;
  if (live.findings) return withDreams.replace(live.findings, () => incoming.findings);
  const first = incoming.dreams || incoming.articles;
  return withDreams.replace(first, () => incoming.findings + first);
}

const index = read(blog, 'index.html');
const incoming = logSections(index);
const articles = [...generated.keys()].filter(path => asset.test(path) && !path.endsWith('.png')
  && !path.endsWith('-details.html'));
validateCatalog(incoming, articles);
// Keep the newest tickets visible above the fold, even with many older findings.
if (articles.length) {
  for (const section of ['findings', 'dreams']) {
    incoming[section] = incoming[section].replace('<details open>', '<details>');
  }
}
stage('devblog/index.html', store(updateLog(incoming)));

// Keep the independent gh-pages push workflow compatible with the same log format.
// Only upgrade reviewed parsers. A changed renderer requires reconciliation.
const parser = '.github/latest.mjs';
const reviewed = readFileSync(new URL('./latest.mjs', import.meta.url), 'utf8').replaceAll('\r\n', '\n');
const upgraded = store(reviewed);
if (!['d05df5d5591c9a7afa03a4045c36bcea4c5ab281', '552b3f528479890bafdb383461b9571fec640cad', upgraded].includes(current.get(parser)?.hash)) {
  throw new Error('Review the customized gh-pages preview renderer before updating');
}
stage(parser, upgraded);
const home = read(site, 'index.html');
if (home.match(/<!-- latest:(?:start|end) -->/g)?.length !== 2) {
  throw new Error('Expected one homepage preview');
}
stage('index.html', store(render(home, index, file => read(blog, file))));

const work = mkdtempSync(join(tmpdir(), 'canai-devlog-'));
try {
  process.env.GIT_INDEX_FILE = join(work, 'index');
  git(['read-tree', site]);
  if (changes.length) git(['update-index', '-z', '--index-info'], changes.join(''));
  console.error('Prepared', articles.length, 'articles, newest', latestPost(index)?.file ?? 'none');
  console.log(git(['write-tree']).trim());
} finally {
  rmSync(work, { recursive: true });
}
