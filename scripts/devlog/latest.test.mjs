import assert from 'node:assert/strict';
import test from 'node:test';
import { latestPost, render } from './latest.mjs';

const home = '<main><!-- latest:start -->old<!-- latest:end --></main>';
const list = content => '<ol class="posts">' + content + '</ol>';
const entry = (day, file, title) => '<li><time datetime="2026-10-' + day +
  'T23:00:00.123456789Z">Date</time><strong class="TESTING">In testing</strong>' +
  '<h2><a href="' + file + '">' + title + '</a></h2></li>';
const post = entry(12, 'CA-261012-ABC123.html', 'Git &amp; &lt;code&gt; $&');

test('previews only articles when newer Dreaming entries precede them', () => {
  const dreams = '<details open><summary>Dreaming · Automatically approved changes</summary>' +
    list('<li id="dream-9de2c643-4ed2-421c-8ad2-cf742dc26c41">' +
      '<time class="meta" datetime="2026-12-01T00:00:00Z">Date</time><p>Added a Lesson.</p></li>') +
    '</details>';
  assert.equal(latestPost(dreams + list(post)).file, 'CA-261012-ABC123.html');
  assert.equal(latestPost(dreams + list(' ')), null);
  assert.throws(() => latestPost(dreams));
  assert.throws(() => latestPost(list(post) + list(post)));
  assert.throws(() => latestPost(dreams + dreams + list(post)));
});

test('keeps the full monthly path in both links and handles newer flat entries', () => {
  const path = '2026/10/CA-261013-ABC234.html';
  const index = list(post + entry(13, path, 'New'));
  const html = render(home, index, file => {
    assert.equal(file, path);
    return '<h2>What changed</h2><p>New report</p>';
  });
  assert.equal(html.split('href="devblog/' + path + '"').length, 3);
  assert.ok(html.includes('<p>New report</p>'));
  assert.equal(latestPost(list(entry(11, path, 'Older') + post)).file, 'CA-261012-ABC123.html');
});

test('chooses by publication time, reads only that article and preserves escaped text', () => {
  const index = list(entry(10, 'CA-261010-ABC123.html', 'Older') + post +
    entry(11, 'CA-261011-ABC123.html', 'Yesterday'));
  const read = file => {
    assert.equal(file, 'CA-261012-ABC123.html');
    return '<h2>What changed</h2><p>One &amp; two.</p><p>Body</p>';
  };
  const html = render(home, index, read);
  assert.ok(html.includes('href="devblog/CA-261012-ABC123.html">Git &amp; &lt;code&gt; $&</a>'));
  assert.ok(html.includes('12 October 2026</time><span>In testing'));
  assert.ok(html.includes('<p>One &amp; two.</p>'));
  assert.ok(!html.includes('Body'));
  assert.equal(render(html, index, read), html);
});

test('keeps the title but omits a missing or non-text excerpt', () => {
  const html = render(home, list(post), () => '<h2>What changed</h2><p><img src="x"></p>');
  assert.ok(html.includes('Git &amp;'));
  assert.ok(!html.includes('<img'));
});

test('an empty log clears an obsolete preview', () => {
  const html = render(home, list('  '), () => assert.fail());
  assert.ok(html.includes('no development updates'));
  assert.ok(!html.includes('old'));
});

test('rejects unexpected paths, markup and invalid timestamps', () => {
  for (const file of ['../index.html', 'CA-ABC-details.html', 'https://example.com',
    '2026/00/CA-261012-ABC123.html', '2026/13/CA-261012-ABC123.html',
    '2026/10/CA-261012-ABC123-details.html', '2026/../CA-261012-ABC123.html']) {
    assert.throws(() => latestPost(list(entry(10, file, 'Title'))));
  }
  assert.throws(() => latestPost(list(post.replace('Git', '<script>'))));
  assert.throws(() => latestPost(list(post.replace('2026-10', '2026-66'))));
});

test('fails safely when a page format changes', () => {
  assert.throws(() => render(home, '<main></main>', () => ''));
  assert.throws(() => render('no markers', list(post), () => ''));
});
