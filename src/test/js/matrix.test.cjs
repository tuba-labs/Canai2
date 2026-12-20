'use strict';

const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {randomUUID} = require('node:crypto');
const {run} = require('../../main/resources/matrix/send.cjs');

const sender = '@canai:test';
const room = '!news:test';
const recipient = '@reader:test';
const device = 'CANAI';
const homeserver = 'https://matrix.test';
const destination = {sender, room, device, homeserver};
const request = {destination, transaction: randomUUID(), body: 'Private test message'};
const encrypted = {type: 'm.room.encryption', content: {algorithm: 'm.megolm.v1.aes-sha2'}};
const member = state_key => ({type: 'm.room.member', state_key, content: {membership: 'join'}});
const ok = body => Response.json(body);

function fixture(t, managed = false) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'canai-matrix-'));
  t.after(() => fs.promises.rm(root, {recursive: true, force: true, maxRetries: 10}));
  const id = randomUUID();
  const dir = managed ? path.join(root, 'board-team', id) : root;
  if (managed) fs.mkdirSync(dir, {recursive: true, mode: 0o700});
  const data = {
    directory: path.join(dir, 'state-' + device),
    profile: {sender, device, homeserver, accessToken: 'test-only', plainRooms: [room]},
    state: [{type: 'm.room.create'}, member(sender), member(recipient)],
    sent: [],
    save() {
      const file = managed ? 'session.json' : 'device-CANAI.json';
      fs.writeFileSync(path.join(dir, file), JSON.stringify(data.profile), {mode: 0o600});
    },
    send(input = request) {
      return run({...input, managed}, dir, async (url, {method, headers, body, redirect}) => {
        assert.equal(redirect, 'error');
        assert.equal(headers.Authorization, 'Bearer ' + data.profile.accessToken);
        const endpoint = decodeURIComponent(new URL(url).pathname.split('/v3/')[1]);
        const payload = body && JSON.parse(body);
        if (data.mock) {
          const override = await data.mock(endpoint, payload, url);
          if (override) return override;
        }
        if (endpoint === 'account/whoami') return ok({user_id: sender, device_id: device});
        if (endpoint.endsWith('/state')) return ok(data.state);
        if (endpoint.endsWith('/state/m.room.encryption')) {
          return Response.json({errcode: 'M_NOT_FOUND'}, {status: 404});
        }
        if (endpoint.includes('/send/')) {
          assert.equal(method, 'PUT');
          data.sent.push({endpoint, payload});
          return ok({event_id: '$' + data.sent.length});
        }
        throw Error('Unexpected endpoint');
      });
    }
  };
  if (managed) Object.assign(data.profile, {id, board: 'team'});
  data.save();
  return data;
}

test('plain text, confirmed vs ambiguous parent loss and access checks', async t => {
  const f = fixture(t);
  assert.deepEqual(await f.send(), {code: 'PLAIN', event: '$1'});
  assert.deepEqual(f.sent[0].payload, {msgtype: 'm.text', body: request.body});
  const reply = {...request, transaction: randomUUID(), parent: '$1'};
  const parent = {event_id: '$1', room_id: room, sender, type: 'm.room.message'};
  for (const [response, code] of [
    [Response.json({errcode: 'M_NOT_FOUND'}, {status: 404}), 'MISSING_PARENT'],
    [ok({...parent, unsigned: {redacted_because: {}}}), 'MISSING_PARENT'],
    [ok({...parent, room_id: '!other:test'}), 'PARENT'],
    [Response.json({}, {status: 403}), 'PARENT'],
    [Response.json({}, {status: 404}), 'REJECTED'],
    [Response.json({}, {status: 502}), 'NETWORK'],
    [ok({...parent, content: {body: 'original'}}), 'PLAIN']
  ]) {
    f.mock = endpoint => endpoint.includes('/event/') && response;
    assert.equal((await f.send(reply)).code, code);
  }
  assert.equal(f.sent.length, 2);
  assert.deepEqual(f.sent[1].payload['m.relates_to'], {'m.in_reply_to': {event_id: '$1'}});
  f.mock = () => Response.json({error: 'secret'}, {status: 401});
  assert.deepEqual(await f.send(), {code: 'AUTH', retryAt: 0});
  f.mock = null;
  f.state.push({type: 'm.room.power_levels', content: {events_default: 10}});
  assert.equal((await f.send()).code, 'PERMISSION');
  f.state.splice(1, 1);
  assert.equal((await f.send()).code, 'MEMBERSHIP');
  assert.equal(f.sent.length, 2);
});

test('automatic acceptance never grants plaintext permission', async t => {
  const f = fixture(t);
  f.profile.plainRooms = [];
  f.save();
  assert.equal((await f.send({...request, trustAllDevices: true})).code, 'ROOM');
  assert.deepEqual(f.sent, []);
});

test('blocks token redirection, device substitution and late encryption changes', async t => {
  const f = fixture(t);
  let calls = 0;
  f.mock = () => { calls++; };
  assert.equal((await f.send({...request, destination: {...destination,
    homeserver: 'https://different.test'}})).code, 'AUTH');
  assert.equal(calls, 0);
  f.mock = () => ok({user_id: sender, device_id: 'OTHER'});
  assert.equal((await f.send()).code, 'AUTH');
  f.mock = endpoint => endpoint.endsWith('/m.room.encryption') && ok(encrypted.content);
  assert.equal((await f.send()).code, 'ROOM');
  f.mock = null;
  assert.equal((await f.send()).code, 'ROOM');
  assert.deepEqual(f.sent, []);
});

test('rate limits survive restart and fail closed on unclear encryption state', async t => {
  const f = fixture(t);
  f.state.push(encrypted);
  assert.match((await f.send()).code, /^(SETUP|ENCRYPTION)$/);
  f.state.pop();
  assert.equal((await f.send()).code, 'ROOM');
  assert.deepEqual(f.sent, []);
  const now = Date.now();
  f.mock = () => Response.json({retry_after_ms: 60000},
    {status: 429, headers: {'Retry-After': '120'}});
  const result = await f.send();
  assert.equal(result.code, 'LIMIT');
  assert.ok(result.retryAt >= now + 120000);
  f.mock = null;
  assert.deepEqual(await f.send(), result);
});

for (const managed of [false, true]) {
  test(`review preserves encryption after losing ${managed ? 'managed' : 'manual'} state`, async t => {
    const f = fixture(t, managed);
    const review = {destination, review: true};
    assert.deepEqual(await f.send(review), {code: 'PLAIN'});
    f.state.push({type: 'm.room.encryption', content: {}});
    assert.equal((await f.send(review)).code, 'ENCRYPTION');
    f.state.pop();
    fs.renameSync(f.directory, f.directory + '-lost');
    assert.equal((await f.send()).code, 'ROOM');
    assert.deepEqual(f.sent, []);
  });
}

test('lost acknowledgement retries same transaction even after parent disappears', async t => {
  const f = fixture(t);
  const reply = {...request, parent: '$first'};
  let attempted;
  f.mock = endpoint => {
    if (endpoint.includes('/event/')) return ok({event_id: reply.parent, room_id: room,
      sender, type: 'm.room.message', content: {body: 'first'}});
    if (endpoint.includes('/send/')) {
      attempted = endpoint;
      throw Error('connection lost');
    }
  };
  assert.equal((await f.send(reply)).code, 'NETWORK');
  f.mock = null;
  assert.equal((await f.send(reply)).code, 'PLAIN');
  assert.equal(f.sent[0].endpoint, attempted);
});

test('managed rooms share a cooldown and device but never a reflected credential', async t => {
  const f = fixture(t, true);
  const other = fixture(t, true);
  f.profile.plainRooms.push('!alerts:test');
  f.save();
  f.mock = endpoint => endpoint.includes('/send/') && ok({event_id: '$test-only'});
  assert.deepEqual(await f.send(), {code: 'NETWORK', retryAt: 0});
  f.profile.accessToken = 'renewed';
  f.save();
  f.mock = null;
  assert.equal((await f.send()).code, 'PLAIN');
  f.mock = () => Response.json({retry_after_ms: 60000}, {status: 429});
  const limited = await f.send();
  f.mock = null;
  const alerts = {...request, destination: {...destination, room: '!alerts:test'}};
  assert.deepEqual(await f.send(alerts), limited);
  assert.equal((await other.send()).code, 'PLAIN');
  other.profile.id = f.profile.id;
  other.save();
  assert.equal((await other.send()).code, 'MATRIX_STORAGE');
});

test('automatic delivery rotates and reaches a new account and a new device on the next send',
  {skip: !process.env.CANAI_TEST_MATRIX_SDK}, async t => {
    const lib = require('@matrix-org/matrix-sdk-crypto-nodejs');
    const f = fixture(t, true);
    f.profile.passphrase = randomUUID();
    f.save();
    f.state.push(encrypted);
    const guest = '@guest:test';
    const devices = {}, claims = {}, readers = [];
    let shares;
    function upload({device_keys: keys, one_time_keys: oneTime}) {
      if (keys) {
        (devices[keys.user_id] ??= {})[keys.device_id] = keys;
        (claims[keys.user_id] ??= {})[keys.device_id] = oneTime;
      }
      return {one_time_key_counts: {signed_curve25519: Object.keys(oneTime ?? {}).length}};
    }
    async function join(user, id) {
      const client = await lib.OlmMachine.initialize(new lib.UserId(user), new lib.DeviceId(id));
      t.after(() => client.close());
      for (const req of await client.outgoingRequests()) {
        if (req.type === lib.RequestType.KeysUpload) {
          const response = upload(JSON.parse(req.body));
          await client.markRequestAsSent(req.id, req.type, JSON.stringify(response));
        }
      }
      readers.push({client, user, id});
    }
    f.mock = (endpoint, payload) => {
      if (endpoint === 'sync') return ok({next_batch: randomUUID(), to_device: {events: []}});
      if (endpoint === 'keys/upload') return ok(upload(payload));
      if (endpoint === 'keys/query') return ok({device_keys: devices});
      if (endpoint === 'keys/claim') {
        const result = {};
        for (const [user, requested] of Object.entries(payload.one_time_keys)) {
          for (const id of Object.keys(requested)) {
            const [key, value] = Object.entries(claims[user][id])[0];
            delete claims[user][id][key];
            (result[user] ??= {})[id] = {[key]: value};
          }
        }
        return ok({one_time_keys: result});
      }
      if (endpoint.startsWith('sendToDevice/')) {
        shares = payload.messages;
        return ok({});
      }
    };
    async function deliver(body) {
      const result = await f.send({...request, body, transaction: randomUUID(), trustAllDevices: true});
      assert.equal(result.code, 'ENCRYPTED');
      const wire = f.sent.at(-1).payload;
      for (const {user, id, client} of readers) {
        const share = {type: 'm.room.encrypted', sender, content: shares[user][id]};
        await client.receiveSyncChanges(JSON.stringify([share]), new lib.DeviceLists(), {}, []);
        const event = {type: 'm.room.encrypted', sender, content: wire, event_id: result.event,
          origin_server_ts: 1000};
        const clear = await client.decryptRoomEvent(JSON.stringify(event), new lib.RoomId(room));
        assert.equal(JSON.parse(clear.event).content.body, body);
      }
    }
    await join(recipient, 'R');
    await deliver('First');
    f.state.push(member(guest));
    await join(guest, 'LAPTOP');
    await join(recipient, 'TABLET');
    await deliver('Second');
    assert.notEqual(f.sent[0].payload.session_id, f.sent[1].payload.session_id);
    assert.equal((await f.send()).code, 'TRUST');
    assert.equal(f.sent.length, 2);
  });

for (const managed of [false, true]) {
  test(`two SDK devices decrypt after reopening a ${managed ? 'managed' : 'manual'} session`,
    {skip: !process.env.CANAI_TEST_MATRIX_SDK}, async t => {
    const lib = require('@matrix-org/matrix-sdk-crypto-nodejs');
    const reader = await lib.OlmMachine.initialize(new lib.UserId(recipient), new lib.DeviceId('R'));
    t.after(() => reader.close());
    const f = fixture(t, managed);
    const passphrase = randomUUID();
    f.profile.passphrase = passphrase;
    f.save();
    f.state.push(encrypted);
    const keys = {}, oneTime = {}, inbox = [], cursors = [];
    function upload(user, payload) {
      if (payload.device_keys) keys[user] = {[payload.device_keys.device_id]: payload.device_keys};
      oneTime[user] = {...oneTime[user], ...payload.one_time_keys};
      return {one_time_key_counts: {signed_curve25519: Object.keys(oneTime[user]).length}};
    }
    for (const req of await reader.outgoingRequests()) {
      if (req.type === lib.RequestType.KeysUpload) {
        const response = upload(recipient, JSON.parse(req.body));
        await reader.markRequestAsSent(req.id, req.type, JSON.stringify(response));
      }
    }
    f.mock = (endpoint, payload, url) => {
      if (endpoint === 'sync') {
        cursors.push(new URL(url).searchParams.get('since'));
        return ok({next_batch: 's' + cursors.length, to_device: {events: []}});
      }
      if (endpoint === 'keys/upload') return ok(upload(sender, payload));
      if (endpoint === 'keys/query') return ok({device_keys: keys, failures: {}});
      if (endpoint === 'keys/claim') {
        const [id, key] = Object.entries(oneTime[recipient])[0];
        delete oneTime[recipient][id];
        return ok({one_time_keys: {[recipient]: {R: {[id]: key}}}, failures: {}});
      }
      if (endpoint.startsWith('sendToDevice/')) {
        inbox.push({sender, type: 'm.room.encrypted', content: payload.messages[recipient].R});
        return ok({});
      }
      if (endpoint.includes('/event/')) return ok({sender, room_id: room, event_id: '$1',
        type: 'm.room.encrypted', content: f.sent[0].payload});
    };
    if (managed) {
      assert.equal((await f.send({destination, review: true})).code, 'ENCRYPTED');
      const inventory = fs.readdirSync(f.directory).find(file => file.startsWith('devices-'));
      const snapshot = JSON.parse(fs.readFileSync(path.join(f.directory, inventory)));
      assert.equal(snapshot.identity, keys[sender][device].keys['ed25519:CANAI']);
      assert.deepEqual(snapshot.devices, [{account: recipient, device: 'R',
        fingerprint: reader.identityKeys.ed25519.toBase64()}]);
      assert.equal(f.profile.trusted, undefined);
    }
    assert.equal((await f.send()).code, 'TRUST');
    assert.deepEqual(inbox, []);
    assert.deepEqual(f.sent, []);
    // Use the same live SDK with automatic acceptance and with saved fingerprints.
    const trustAllDevices = !managed;
    if (!trustAllDevices) f.profile.trusted = {[recipient]: {R: reader.identityKeys.ed25519.toBase64()}};
    f.save();
    const originalKey = keys[sender][device].keys['ed25519:CANAI'];
    const normal = f.mock;
    f.mock = (endpoint, payload, url) => endpoint.startsWith('sendToDevice/')
      ? Response.json({}, {status: 503}) : normal(endpoint, payload, url);
    assert.equal((await f.send({...request, trustAllDevices})).code, 'NETWORK');
    assert.deepEqual(f.sent, []);
    f.mock = normal;
    for (const input of [request, {...request, parent: '$1', transaction: randomUUID()}]) {
      if (input.parent) {
        f.profile.accessToken = 'renewed';
        f.save();
      }
      assert.equal((await f.send({...input, trustAllDevices})).code, 'ENCRYPTED');
      const {endpoint, payload} = f.sent.at(-1);
      assert.match(endpoint, /send\/m.room.encrypted\//);
      assert.equal(JSON.stringify(payload).includes(input.body), false);
      assert.equal(payload['m.relates_to']?.['m.in_reply_to'].event_id, input.parent);
      await reader.receiveSyncChanges(JSON.stringify(inbox.splice(0)), new lib.DeviceLists(), {}, []);
      const event = {sender, type: 'm.room.encrypted', content: payload, origin_server_ts: 1000,
        event_id: '$' + f.sent.length};
      const decrypted = await reader.decryptRoomEvent(JSON.stringify(event), new lib.RoomId(room));
      const {type, content} = JSON.parse(decrypted.event);
      assert.equal(type, 'm.room.message');
      assert.equal(content.msgtype, 'm.text');
      assert.equal(content.body, input.body);
    }
    assert.equal(keys[sender][device].keys['ed25519:CANAI'], originalKey);
    assert.deepEqual(cursors, managed ? [null, 's1', 's2', 's3', 's4'] : [null, 's1', 's2', 's3']);
    if (managed) {
      const reply = {...request, parent: '$1', transaction: randomUUID()};
      const accepted = new Set();
      let parentLookups = 0;
      f.mock = (endpoint, payload, url) => {
        if (endpoint.includes('/event/') && ++parentLookups > 1) {
          return Response.json({errcode: 'M_NOT_FOUND'}, {status: 404});
        }
        if (endpoint.includes('/send/')) {
          assert.deepEqual(payload['m.relates_to'], {'m.in_reply_to': {event_id: '$1'}});
          if (accepted.has(endpoint)) return ok({event_id: '$recovered'});
          accepted.add(endpoint);
          throw Error('lost acknowledgement');
        }
        return normal(endpoint, payload, url);
      };
      assert.equal((await f.send(reply)).code, 'NETWORK');
      delete f.profile.trusted[recipient];
      f.save();
      assert.equal((await f.send(reply)).code, 'TRUST');
      f.profile.trusted[recipient] = {R: reader.identityKeys.ed25519.toBase64()};
      f.save();
      assert.deepEqual(await f.send(reply), {code: 'ENCRYPTED', event: '$recovered'});
      assert.deepEqual([...accepted], ['rooms/' + room + '/send/m.room.encrypted/' + reply.transaction]);
      assert.equal(parentLookups, 1);
      f.mock = normal;
    }
    if (trustAllDevices) {
      assert.equal((await f.send()).code, 'TRUST');
      const normalKeys = keys[recipient].R;
      keys[recipient].R = {...normalKeys, signatures: {}};
      assert.equal((await f.send({...request, trustAllDevices})).code, 'KEYS');
      keys[recipient].R = normalKeys;
    }
    delete keys[recipient];
    assert.equal((await f.send()).code, 'KEYS');
    f.profile.passphrase = randomUUID();
    f.save();
    assert.equal((await f.send()).code, 'ENCRYPTION');
    if (!managed) {
      const lost = fixture(t);
      fs.copyFileSync(path.join(path.dirname(f.directory), 'identity-' + device),
        path.join(path.dirname(lost.directory), 'identity-' + device));
      assert.equal((await lost.send()).code, 'ENCRYPTION');
      assert.deepEqual(lost.sent, []);
    } else {
      const lost = fixture(t, true);
      const original = path.dirname(f.directory);
      const restored = path.join(path.dirname(path.dirname(lost.directory)), f.profile.id);
      fs.mkdirSync(restored, {mode: 0o700});
      fs.copyFileSync(path.join(original, 'identity'), path.join(restored, 'identity'));
      fs.writeFileSync(path.join(restored, 'session.json'),
        JSON.stringify({...f.profile, passphrase}), {mode: 0o600});
      delete keys[sender];
      const unexpected = () => { throw Error('must not contact server'); };
      assert.equal((await run({destination, review: true, managed}, restored, unexpected)).code,
        'ENCRYPTION');
      assert.equal((await run({...request, managed}, restored, unexpected)).code, 'ENCRYPTION');
      assert.equal(keys[sender], undefined);
    }
    assert.equal(f.sent.length, 2);
  });
}
