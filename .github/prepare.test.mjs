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
const dream = 'dream-9de2c643-4ed2-421c-8ad2-cf742dc26c41';
const another = 'dream-a5529767-cc72-4eed-a252-3b549867bda9';
const dreams = (...ids) => `<details open>
  <summary>Dreaming · Automatically approved changes</summary>
  <ol class="posts">
    ${ids.map(id => `<li id="${id}">
      <time class="meta" datetime="2026-12-01T12:00:00Z">2026-12-01T12:00:00Z</time>
      <p>Added a Lesson to preserve a reusable finding.</p>
    </li>`).join('\n')}
  </ol>
</details>`;
const catalog = (...ids) => JSON.stringify([{ path: monthly }, { path: flat },
  ...ids.map(id => ({ path: 'index.html#' + id }))]);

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
    'articles.json': catalog(),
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

test('returns from announcement links to the Devblog without changing canonical pages', t => {
  const { old, blog, commit, prepare, publication, read } = fixture(t);
  const page = (prefix, index) => article(1) +
    '<nav><a href="' + prefix + index + '">Development log</a></nav>' +
    '<a href="ticket-details.html">Ticket details</a><img src="shot.png">' +
    '<footer><a href="' + prefix + index + '">All updates</a></footer>';
  const pages = { [flat]: '', [monthly]: '../../', [details]: '../../' };
  const source = commit(blog, Object.fromEntries(Object.entries(pages)
    .map(([path, prefix]) => [path, page(prefix, 'index.html')])));
  const tree = prepare(old, source);
  for (const [path, prefix] of Object.entries(pages)) {
    assert.equal(read(tree, path), page(prefix, 'devblog/'));
    assert.equal(read(tree, 'devblog/' + path), read(source, path));
  }
  assert.equal(prepare(publication(tree, old, source), source), tree);
});

test('adds and refreshes Dreaming without replacing owner content or the article preview', t => {
  const { old, blog, commit, prepare, publication, read } = fixture(t);
  const posts = read(blog, 'index.html');
  const mixed = commit(blog, {
    'index.html': dreams(dream) + posts, 'articles.json': catalog(dream)
  });
  const tree = prepare(old, mixed);
  const home = read(tree, 'index.html');
  assert.ok(home.includes('href="devblog/' + monthly + '"'));
  assert.ok(!home.includes('Dreaming'));
  const log = 'devblog/index.html';
  const collapsed = (...ids) => dreams(...ids).replace('<details open>', '<details>');
  assert.equal(read(tree, log), '<nav>Home</nav>' + collapsed(dream) + posts);
  assert.equal(read(tree, 'devblog/articles.json'), catalog(dream));
  const published = publication(tree, old, mixed);
  assert.equal(prepare(published, mixed), tree);

  const owner = section => '<nav>Custom</nav>' + section + '<p>News</p>' + posts;
  const site = commit(published, { [log]: owner(collapsed(dream)) });
  const next = commit(mixed, {
    'index.html': dreams(another, dream) + posts, 'articles.json': catalog(another, dream)
  });
  const refreshed = prepare(site, next);
  assert.equal(read(refreshed, log), owner(collapsed(another, dream)));
  assert.equal(read(refreshed, 'index.html'), home);
  assert.equal(read(refreshed, 'devblog/articles.json'), catalog(another, dream));
  const edited = commit(site, { [log]: owner(collapsed(dream).replace('Lesson', 'Custom')) });
  assert.throws(() => prepare(edited, next), /Review remote edits/);
  const corrected = commit(next, { [monthly]: article(2) });
  const updated = prepare(publication(refreshed, site, next), corrected);
  assert.equal(read(updated, log), read(refreshed, log));
  assert.match(read(updated, 'index.html'), /Revision 2/);
});

test('keeps accepted pages separate from automatic anchors and owner content', t => {
  const { old, blog, commit, prepare, publication, read } = fixture(t);
  const page = another + '.html';
  const section = text => '<details open><summary>Dreaming · Accepted findings</summary>' +
    '<ol class="posts"><li><h2><a href="' + page + '">' + text + '</a></h2></li></ol></details>';
  const index = section('Public') + dreams(dream) + read(blog, 'index.html');
  const mixed = commit(blog, {
    'index.html': index, [page]: '<a href="index.html">All updates</a>',
    'articles.json': catalog(dream, another).replace('index.html#' + another, page)
  });
  const tree = prepare(old, mixed);
  assert.equal(read(tree, page), '<a href="devblog/">All updates</a>');
  assert.equal(read(tree, 'devblog/' + page), read(mixed, page));
  const collapsed = index.replaceAll('<details open>', '<details>');
  assert.equal(read(tree, 'devblog/index.html'), '<nav>Home</nav>' + collapsed);
  assert.ok(!read(tree, 'index.html').includes(page));
  const published = publication(tree, old, mixed);
  const site = commit(published, { 'devblog/index.html': collapsed.replace('</details>', '</details>Owner') });
  assert.ok(read(prepare(site, mixed), 'devblog/index.html').includes('</details>Owner'));
  assert.throws(() => prepare(old, commit(mixed, { 'articles.json': catalog(dream) })), /disagree/);
  assert.throws(() => prepare(old, commit(mixed, { 'index.html': index.replace(page, flat) })), /disagree/);
});

test('requires a unique catalog path per article file and per Dreaming anchor', t => {
  const { old, blog, commit, prepare, read } = fixture(t);
  const posts = read(blog, 'index.html');
  for (const [section, json] of [
    ['', catalog(dream)],
    [dreams(dream), catalog()],
    [dreams(dream), catalog(another)],
    [dreams(dream), catalog(dream, dream)],
    [dreams(dream, dream), catalog(dream, another)],
    [dreams('dream-invalid'), catalog('dream-invalid')],
    [dreams(dream), catalog(dream).replace(monthly, flat)],
    [dreams(dream), catalog(dream).replace(monthly, 'index.html#' + another)]
  ]) {
    const invalid = commit(blog, { 'index.html': section + posts, 'articles.json': json });
    assert.throws(() => prepare(old, invalid), /disagree/);
  }
});

test('allows Dreaming before the first article but never clears published articles', t => {
  const { old, commit, prepare, read } = fixture(t);
  const empty = '<ol class="posts"></ol>';
  const initial = commit(null, { 'index.html': empty, 'blog.css': 'css' });
  const first = commit(null, {
    'index.html': read(old, 'index.html'), '.github/latest.mjs': parser,
    'devblog/index.html': '<nav>Home</nav>' + empty
  }, 'Publish project website from canai-blog ' + initial);
  const only = {
    'index.html': dreams(dream) + empty,
    'articles.json': JSON.stringify([{ path: 'index.html#' + dream }])
  };
  const tree = prepare(first, commit(initial, only));
  assert.equal(read(tree, 'devblog/index.html'), '<nav>Home</nav>' + only['index.html']);
  assert.match(read(tree, 'index.html'), /no development updates/);
  const previous = commit(first, { 'devblog/index.html': list() },
    'Publish project website from canai-blog ' + initial);
  assert.throws(() => prepare(previous, commit(initial, only)), /clear published articles/);
});

test('excludes the blog push trigger and rejects other workflow files', t => {
  const { old, blog, commit, prepare } = fixture(t);
  const withTrigger = commit(blog, { '.github/workflows/publish-devblog.yml': 'trigger' });
  assert.equal(prepare(old, withTrigger), prepare(old, blog));
  const unexpected = commit(withTrigger, { '.github/workflows/other.yml': 'other' });
  assert.throws(() => prepare(old, unexpected), /Unexpected generated file/);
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
