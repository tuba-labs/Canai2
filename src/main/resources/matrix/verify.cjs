'use strict';

const fs = require('node:fs');
const {sdk} = require('./crypto.cjs');

try {
  const directory = JSON.parse(fs.readFileSync(0, 'utf8'));
  sdk(directory);
  process.stdout.write('true');
} catch {
  process.stdout.write('false');
}
