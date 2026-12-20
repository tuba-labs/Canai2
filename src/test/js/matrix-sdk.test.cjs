'use strict';

const assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {test} = require('node:test');
const {sdk} = require('../../main/resources/matrix/crypto.cjs');

test('the delivery SDK rejects missing, outdated or incomplete installations', t => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'matrix-sdk-'));
  t.after(() => fs.rmSync(root, {recursive: true, force: true}));
  for (const mode of ['missing', 'version', 'binary', 'stub']) {
    const directory = path.join(root, mode);
    if (mode !== 'missing') {
      fs.mkdirSync(directory);
      fs.writeFileSync(path.join(directory, 'package.json'), JSON.stringify({
        name: '@matrix-org/matrix-sdk-crypto-nodejs',
        version: mode === 'version' ? '0.7.0' : '0.8.0'
      }));
      fs.writeFileSync(path.join(directory, 'index.js'), mode === 'binary'
        ? "require('./missing.node')" : 'module.exports = {};');
    }
    assert.throws(() => sdk(directory), {code: 'SETUP'});
  }
});

test('a shared native SDK is usable after installation',
  {skip: !process.env.CANAI_TEST_MATRIX_SDK}, async t => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'matrix-sdk-'));
    t.after(() => fs.rmSync(root, {recursive: true, force: true}));
    const directory = path.join(root, 'sdk');
    fs.mkdirSync(directory);
    // A separate process mirrors the helper and releases the native file lock on Windows.
    const load = () => execFileSync(process.execPath, ['-e', "require('./crypto.cjs').sdk()"], {
      cwd: path.resolve(__dirname, '../../main/resources/matrix'),
      env: {...process.env, CANAI_MATRIX_ROOT: root}, stdio: 'pipe'
    });
    assert.throws(load);
    const installed = require.resolve('@matrix-org/matrix-sdk-crypto-nodejs/package.json');
    fs.cpSync(path.dirname(installed), directory, {recursive: true});
    assert.doesNotThrow(load);
  });
