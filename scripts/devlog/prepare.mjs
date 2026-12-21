// Assemble a Git tree from two fetched commits. Never check out or run code from either input.
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { latestPost, render } from './latest.mjs';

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

// The board advertises site-root article links. The homepage links into devblog/.
const asset = /^(?:20\d\d\/(?:0[1-9]|1[0-2])\/)?CA-\d{6}-[A-Z2-9]{6}(?:-details\.html|\.html|-\d+-\d+\.png)$/;
for (const [path, file] of generated) {
  if (file.type === 'tree') continue;
  if (file.mode !== '100644' || !(asset.test(path)
      || ['.nojekyll', 'index.html', 'articles.json', 'blog.css'].includes(path))) {
    throw new Error('Unexpected generated file: ' + path);
  }
  if (path === '.nojekyll' || path === 'index.html') continue;
  stage('devblog/' + path, file.hash, true);
  if (path !== 'articles.json') stage(path, file.hash, true);
}
if (!generated.has('blog.css') || !generated.has('articles.json')) {
  throw new Error('Incomplete generated site');
}

// Keep the remote log page, including its Home link and any new navigation.
const posts = /<ol class="posts">[\s\S]*?<\/ol>/g;
function list(html) {
  const matches = html.match(posts);
  if (matches?.length !== 1) throw new Error('Expected one development log list');
  return matches[0];
}

const index = read(blog, 'index.html');
const incoming = list(index);
const remote = read(site, 'devblog/index.html');
if (list(remote) !== incoming && list(remote) !== list(read(previous, 'devblog/index.html'))) {
  throw new Error('Review remote edits inside the development log list');
}
const catalog = JSON.parse(read(blog, 'articles.json'));
const paths = new Set(catalog.map(post => post.path));
const articles = [...generated.keys()].filter(path => asset.test(path) && !path.endsWith('.png')
  && !path.endsWith('-details.html'));
const links = [...incoming.matchAll(/<h2>\s*<a href="([^"]+)">/g)].map(match => match[1]);
if (!articles.length || articles.length !== paths.size || catalog.length !== paths.size
    || articles.some(path => !paths.has(path)) || links.length !== paths.size
    || new Set(links).size !== paths.size || links.some(path => !paths.has(path))) {
  throw new Error('Generated articles, catalog and index disagree');
}
stage('devblog/index.html', store(remote.replace(posts, () => incoming)));

// The independent gh-pages push workflow must be able to read monthly paths too.
// Only upgrade the reviewed flat-only parser. A changed renderer requires reconciliation.
const parser = '.github/latest.mjs';
const reviewed = readFileSync(new URL('./latest.mjs', import.meta.url), 'utf8').replaceAll('\r\n', '\n');
const upgraded = store(reviewed);
if (!['d05df5d5591c9a7afa03a4045c36bcea4c5ab281', upgraded].includes(current.get(parser)?.hash)) {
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
  console.error('Prepared', articles.length, 'articles, newest', latestPost(index).file);
  console.log(git(['write-tree']).trim());
} finally {
  rmSync(work, { recursive: true });
}
