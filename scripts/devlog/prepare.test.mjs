import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

const flat = 'CA-261020-ABC234.html';
const monthly = '2026/11/CA-261101-ABC235.html';
const image = monthly.replace('.html', '-1-0.png');
const details = monthly.replace('.html', '-details.html');
const parser = readFileSync(new URL('./latest.mjs', import.meta.url), 'utf8').replaceAll('\r\n', '\n');
const article = revision => '<meta name="canai-revision" content="' + revision +
  '"><h2>What changed</h2><p>Revision ' + revision + '</p>';
const entry = (path, date) => '<li><time datetime="' + date + 'T12:00:00Z"></time>' +
  '<strong>Approved</strong><h2><a href="' + path + '">News</a></h2></li>';
const list = (latest = '') => '<ol class="posts">' + latest + entry(flat, '2026-10-20') + '</ol>';

function fixture(t) {
  const cwd = mkdtempSync(join(tmpdir(), 'devlog-test-'));
  t.after(() => rmSync(cwd, { recursive: true, force: true }));
  const options = { cwd, encoding: 'utf8', stdio: 'pipe' };
  const git = (...args) => execFileSync('git', args, options).trim();
  git('init', '-q');
  git('config', 'user.name', 'Fixture');
  git('config', 'user.email', 'fixture@example.org');
  git('config', 'core.autocrlf', 'false');

  function commit(parent, files, message = 'Edit') {
    if (parent) git('read-tree', parent);
    else git('read-tree', '--empty');
    for (const [name, input] of Object.entries(files)) {
      const hash = execFileSync('git', ['hash-object', '-w', '--stdin'], { ...options, input }).trim();
      git('update-index', '--add', '--cacheinfo', '100644', hash, name);
    }
    return git('commit-tree', git('write-tree'), ...(parent ? ['-p', parent] : []), '-m', message);
  }

  const publication = (tree, parent, blog) => git('commit-tree', tree, '-p', parent, '-m',
    'Publish project website from canai-blog ' + blog);
  const prepare = (site, blog) => execFileSync(process.execPath,
    [fileURLToPath(new URL('./prepare.mjs', import.meta.url)), site, blog], options).trim();
  const first = commit(null, { 'index.html': list(), [flat]: article(1), 'blog.css': 'css' });
  const old = commit(null, {
    'index.html': 'Owner<!-- latest:start -->old<!-- latest:end -->',
    'devblog/index.html': '<nav>Home</nav>' + list(),
    '.github/latest.mjs': parser,
    [flat]: article(1), ['devblog/' + flat]: article(1)
  }, 'Publish project website from canai-blog ' + first);
  const blog = commit(first, {
    'index.html': list(entry(monthly, '2026-11-01')),
    'articles.json': JSON.stringify([{ path: monthly }, { path: flat }]),
    [monthly]: article(1), [image]: 'png', [details]: 'details'
  });
  return { old, blog, commit, prepare, publication, read: (tree, name) => git('show', tree + ':' + name) };
}

test('rebuilds from newer owner edits, preserves both URL bases and repeats without a diff', t => {
  const { old, blog, commit, prepare, publication, read } = fixture(t);
  const site = commit(old, {
    'index.html': 'Tour<!-- latest:start -->old<!-- latest:end -->Privacy',
    'devblog/index.html': '<nav>Custom</nav>' + list(),
    'assets/extra.png': 'new screenshot', 'devblog/about.html': 'custom'
  });
  const tree = prepare(site, blog);
  assert.match(read(tree, 'index.html'), /^Tour.*latest:start[\s\S]*Revision 1[\s\S]*Privacy$/);
  assert.equal(read(tree, 'devblog/index.html'), '<nav>Custom</nav>' + read(blog, 'index.html'));
  assert.equal(read(tree, 'assets/extra.png'), 'new screenshot');
  assert.equal(read(tree, 'devblog/about.html'), 'custom');
  for (const path of [flat, monthly, image, details, 'blog.css']) {
    for (const prefix of ['', 'devblog/']) assert.equal(read(tree, prefix + path), read(blog, path));
  }
  const published = publication(tree, site, blog);
  assert.equal(prepare(published, blog), tree);
  const correction = commit(blog, { [monthly]: article(2), [flat]: article(3) });
  const corrected = prepare(published, correction);
  assert.match(read(corrected, 'index.html'), /Revision 2/);
  assert.equal(read(corrected, 'devblog/' + monthly), article(2));
  assert.equal(read(corrected, flat), article(3));
  assert.equal(read(corrected, 'devblog/index.html'), read(tree, 'devblog/index.html'));
});

test('stops on conflicting edits, divergent history and unexpected source files', t => {
  const { old, blog, commit, prepare } = fixture(t);
  for (const name of ['.github/latest.mjs', 'devblog/' + flat, monthly, 'devblog/index.html']) {
    const edited = commit(old, { [name]: 'custom' });
    assert.throws(() => prepare(edited, blog), /Review|Expected one/);
  }
  assert.throws(() => prepare(old, commit(null, { 'index.html': list() })), /merge-base/);
  assert.throws(() => prepare(old, commit(blog, { 'style.css': 'unrelated' })), /Unexpected generated/);
  assert.throws(() => prepare(old, commit(blog, { 'articles.json': '[]' })), /disagree/);
});
