import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

// BlogRenderer can put two collapsible Dreaming lists before the article list.
// Both the website sync and the standalone gh-pages preview use this parser.
export function logSections(index) {
  const posts = /<ol class="posts">[\s\S]*?<\/ol>/g;
  const accepted = /<details(?: open)?>\s*<summary>Dreaming · Accepted findings<\/summary>[\s\S]*?<\/details>/;
  const automatic = /<details(?: open)?>\s*<summary>Dreaming · Automatically approved changes<\/summary>[\s\S]*?<\/details>/;
  const findings = index.match(accepted)?.[0] ?? '';
  const dreams = index.match(automatic)?.[0] ?? '';
  const lists = index.replace(findings, '').replace(dreams, '').match(posts);
  if (lists?.length !== 1 || [dreams, findings].some(s => s && s.match(posts)?.length !== 1)) {
    throw new Error('Expected one article list and distinct optional Dreaming sections');
  }
  return { articles: lists[0], dreams, findings };
}

// Canai's devblog template publishes escaped text, UTC instants and ticket filenames.
// Keep the escaping intact. Only copy text nodes, never arbitrary markup or URLs.
export function latestPost(index) {
  const { articles } = logSections(index);
  if (/^<ol class="posts">\s*<\/ol>$/.test(articles)) return null;

  let latest;
  for (const [, item] of articles.matchAll(/<li>([\s\S]*?)<\/li>/g)) {
    const instant = item.match(/<time datetime="(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d+)?Z)">/)?.[1];
    const status = item.match(/<strong\b[^>]*>([^<>]+)<\/strong>/)?.[1];
    const link = item.match(/<h2>\s*<a href="((?:20\d\d\/(?:0[1-9]|1[0-2])\/)?CA-\d{6}-[A-Z0-9]{6}\.html)">([^<>]+)<\/a>\s*<\/h2>/);
    const published = Date.parse(instant);
    if (!Number.isFinite(published) || !status || !link) throw new Error('Invalid log entry');
    if (!latest || published > latest.published) {
      latest = { published, status, file: link[1], title: link[2] };
    }
  }
  if (!latest) throw new Error('Unrecognised development log format');
  return latest;
}

function preview(post, article) {
  if (!post) return '<p>There are no development updates yet.</p>';
  const day = new Date(post.published);
  const date = day.toLocaleDateString('en-GB', {
    day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC'
  });
  const href = 'devblog/' + post.file;
  const summary = article.match(/<h2>What changed<\/h2>\s*<p>([^<>]+)<\/p>/)?.[1];
  const lines = [
    '<div class="meta"><time datetime="' + day.toISOString().slice(0, 10) + '">' +
      date + '</time><span>' + post.status + '</span></div>',
    '<h3><a href="' + href + '">' + post.title + '</a></h3>'
  ];
  if (summary) lines.push('<p>' + summary + '</p>');
  lines.push('<a class="link" href="' + href + '">Read entry <svg aria-hidden="true"><use href="#arrow"/></svg></a>');
  return lines.join('\n        ');
}

export function render(home, index, readArticle) {
  const block = /<!-- latest:start -->[\s\S]*?<!-- latest:end -->/;
  if (!block.test(home)) throw new Error('Missing homepage preview markers');
  const post = latestPost(index);
  const html = preview(post, post && readArticle(post.file));
  return home.replace(block, () =>
    '<!-- latest:start -->\n        ' + html + '\n        <!-- latest:end -->');
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const read = file => readFileSync(file, 'utf8');
  const home = read('index.html');
  const result = render(home, read('devblog/index.html'), file => read('devblog/' + file));
  if (result !== home) writeFileSync('index.html', result);
}
