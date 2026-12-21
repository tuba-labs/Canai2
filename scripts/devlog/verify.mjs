// Check the served bytes, including corrections that leave the homepage unchanged.
import { execFileSync } from 'node:child_process';
import { setTimeout as delay } from 'node:timers/promises';
import { latestPost } from './latest.mjs';

const commit = process.argv[2];
if (!/^[a-f0-9]{40}$/.test(commit)) throw new Error('Expected a website commit');
const read = path => execFileSync('git', ['cat-file', 'blob', commit + ':' + path]);
const index = 'devblog/index.html';
const newest = latestPost(read(index).toString());
const paths = new Set(['index.html', index, 'devblog/articles.json']);
if (newest) {
  paths.add(newest.file);
  paths.add('devblog/' + newest.file);
}
const changed = execFileSync('git', ['diff', '--name-only', commit + '^', commit, '--', 'devblog/'],
  { encoding: 'utf8' });
for (const path of changed.split('\n')) {
  if (/^devblog\/dream-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\.html$/.test(path)
      || /^devblog\/(?:20\d\d\/\d\d\/)?CA-\d{6}-[A-Z2-9]{6}\.html$/.test(path)) {
    paths.add(path);
    paths.add(path.slice('devblog/'.length));
  }
}

async function matches(path) {
  const url = new URL(path, 'https://www.tubalabs.org/Canai2/');
  url.searchParams.set('revision', commit);
  const expected = read(path);
  try {
    const response = await fetch(url, { redirect: 'error', cache: 'no-store',
      signal: AbortSignal.timeout(10000) });
    return response.ok && expected.equals(Buffer.from(await response.arrayBuffer()));
  } catch (error) {
    console.warn(path, error.message);
    return false;
  }
}

for (let attempt = 0; attempt < 30; attempt++) {
  if (attempt) await delay(10000);
  for (const path of paths) {
    if (!await matches(path)) break;
    paths.delete(path);
  }
  if (!paths.size) {
    console.log('Public homepage, log and article checks passed for', commit);
    break;
  }
  console.log('Waiting for Pages to serve', paths.values().next().value);
}
if (paths.size) throw new Error('Public content still pending for ' + [...paths].join(', '));
