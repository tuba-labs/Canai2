'use strict';

const assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {test} = require('node:test');
const {connect} = require('../../main/resources/matrix/connect.cjs');
const {sdk} = require('../../main/resources/matrix/crypto.cjs');

const homeserver = 'https://intranet:9443/chat/api';
const sender = '@sender:private.test';
const device = 'CANAI_fixture';
const room = '!one:private.test';
const account = {user_id: sender, device_id: device};
const credentials = {homeserver, sender, device, room, password: ' password with spaces '};
const token = {homeserver, sender, device, room, accessToken: 'fixture-token'};
const member = {type: 'm.room.member', state_key: sender, content: {membership: 'join'}};
const encrypted = {type: 'm.room.encryption', content: {algorithm: 'm.megolm.v1.aes-sha2'}};
const levels = {type: 'm.room.power_levels', content: {events: {'m.room.encrypted': 50}}};
const create = {type: 'm.room.create'};

function fixture(events = [create, member]) {
  const calls = [];
  const state = {
    calls,
    flows: [{type: 'm.login.password'}],
    owner: account,
    login: {...account, access_token: token.accessToken},
    async transport(url, options) {
      const endpoint = url.slice((homeserver + '/_matrix/client/v3/').length);
      calls.push({url, endpoint, ...options});
      const failure = state.override?.(endpoint, options);
      if (failure) return failure;
      if (endpoint === 'login') return Response.json(options.method === 'GET'
        ? {flows: state.flows} : state.login);
      if (endpoint === 'logout') return Response.json({});
      if (endpoint === 'account/whoami') return Response.json(state.owner);
      if (endpoint === 'rooms/!one%3Aprivate.test/state') return Response.json(events);
      throw Error();
    }
  };
  return state;
}

test('password discovery, dedicated device, private prefix and consent', async () => {
  const f = fixture();
  const input = {...credentials};
  assert.deepEqual(await connect(input, f.transport), {code: 'CONSENT'});
  assert.equal(input.password, '');
  assert.deepEqual(f.calls.map(c => c.endpoint), ['login', 'login', 'account/whoami',
    'rooms/!one%3Aprivate.test/state', 'logout']);
  assert.ok(f.calls.every(c => c.redirect === 'error' &&
    c.url.startsWith(homeserver + '/_matrix/client/v3/')));
  assert.equal(f.calls[0].headers.Authorization, undefined);
  assert.equal(f.calls[1].headers.Authorization, undefined);
  assert.deepEqual(JSON.parse(f.calls[1].body), {
    type: 'm.login.password', device_id: device, initial_device_display_name: 'Canai notifications',
    identifier: {type: 'm.id.user', user: sender}, password: credentials.password
  });
  for (const call of f.calls.slice(2)) {
    assert.equal(call.headers.Authorization, 'Bearer ' + token.accessToken);
    assert.ok(!JSON.stringify(call).includes(credentials.password));
  }
  assert.deepEqual(await connect({...credentials, allowPlain: true}, f.transport),
    {code: 'PLAIN', accessToken: token.accessToken});
});

test('no password submission for SSO, no token substitution or identity mismatch', async () => {
  const f = fixture();
  f.flows = [{type: 'm.login.sso'}];
  assert.deepEqual(await connect({...credentials}, f.transport), {code: 'UNSUPPORTED'});
  assert.equal(f.calls.length, 1);
  assert.equal(f.calls[0].body, undefined);
  const advanced = {...token, allowPlain: true};
  assert.equal((await connect(advanced, f.transport)).code, 'PLAIN');
  for (const owner of [{...account, user_id: '@other:test'}, {...account, device_id: 'OTHER'},
    {user_id: sender}]) {
    f.owner = owner;
    assert.deepEqual(await connect(advanced, f.transport), {code: 'IDENTITY'});
  }
  assert.ok(!f.calls.some(c => c.method === 'POST'));
  f.flows = [{type: 'm.login.password'}];
  f.login.device_id = 'OTHER';
  assert.deepEqual(await connect({...credentials}, f.transport), {code: 'IDENTITY'});
});

test('rejects redirects, TLS, expired tokens and bad passwords without returning secrets', async () => {
  for (const [status, code] of [[307, 'REDIRECT'], [403, 'PASSWORD'], [429, 'LIMIT']]) {
    const f = fixture();
    f.override = (_, options) => options.method === 'POST'
      && Response.json({error: credentials.password}, {status});
    assert.deepEqual(await connect({...credentials}, f.transport), {code});
    assert.equal(f.calls.length, 2);
  }
  const f = fixture();
  f.override = () => Response.json({error: token.accessToken}, {status: 401});
  assert.deepEqual(await connect({...token}, f.transport), {code: 'AUTH'});
  f.override = () => { throw new Error('failed', {cause: {code: 'CERT_HAS_EXPIRED'}}); };
  assert.deepEqual(await connect({...credentials}, f.transport), {code: 'TLS'});
});

test('checks joined membership, event-specific power and encryption runtime without sending', async () => {
  for (const [events, code] of [
    [[create], 'MEMBERSHIP'], [[create, member, levels, encrypted], 'PERMISSION'],
    [[create, member, {...encrypted, content: {}}], 'ENCRYPTION'],
    [[create, member, encrypted], 'ENCRYPTED']
  ]) {
    const f = fixture(events);
    const result = await connect({...token, allowPlain: true}, f.transport, () => {});
    assert.equal(result.code, code);
    assert.deepEqual(f.calls.map(c => c.method), ['GET', 'GET']);
  }
  const f = fixture([create, member, encrypted]);
  assert.deepEqual(await connect({...token}, f.transport, () => { throw Error(); }), {code: 'SDK'});
});

test('SDK failures retire only the new login and never affect a plain room', async t => {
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
    const f = fixture([create, member, encrypted]);
    assert.deepEqual(await connect({...credentials}, f.transport, () => sdk(directory)),
      {code: 'SDK'});
    assert.equal(f.calls.at(-1).endpoint, 'logout');
    assert.equal((await connect({...token, allowPlain: true}, fixture().transport,
      () => assert.fail('plain room required SDK'))).code, 'PLAIN');
  }
});

test('a shared native SDK lets another encrypted connection proceed',
  {skip: !process.env.CANAI_TEST_MATRIX_SDK}, async t => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'matrix-sdk-'));
    t.after(() => fs.rmSync(root, {recursive: true, force: true}));
    const directory = path.join(root, 'sdk');
    fs.mkdirSync(directory);
    const f = fixture([create, member, encrypted]);
    // A separate process mirrors the helper and releases the native file lock on Windows.
    const load = () => execFileSync(process.execPath, ['-e', "require('./crypto.cjs').sdk()"], {
      cwd: path.resolve(__dirname, '../../main/resources/matrix'),
      env: {...process.env, CANAI_MATRIX_ROOT: root}, stdio: 'pipe'
    });
    assert.deepEqual(await connect({...token}, f.transport, load), {code: 'SDK'});
    const installed = require.resolve('@matrix-org/matrix-sdk-crypto-nodejs/package.json');
    fs.cpSync(path.dirname(installed), directory, {recursive: true});
    assert.equal((await connect({...token}, f.transport, load)).code, 'ENCRYPTED');
    assert.equal((await connect({...credentials}, f.transport, load)).code, 'ENCRYPTED');
  });
