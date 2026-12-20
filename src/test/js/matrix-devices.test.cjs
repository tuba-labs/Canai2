'use strict';

const {test} = require('node:test');
const assert = require('node:assert/strict');
const {generateKeyPairSync, randomBytes, sign} = require('node:crypto');
const {inventory, trustedRecipients} = require('../../main/resources/matrix/devices.cjs');

const sender = '@sender:test';
const reader = '@reader:test';
const signing = new Map();
function fingerprint() {
  const pair = generateKeyPairSync('ed25519');
  const key = Buffer.from(pair.publicKey.export({format: 'jwk'}).x, 'base64url')
    .toString('base64').slice(0, -1);
  signing.set(key, pair.privateKey);
  return key;
}
const self = fingerprint();
const selfCurve = randomBytes(32).toString('base64').slice(0, -1);
const first = fingerprint();
const next = fingerprint();
const profile = {sender, device: 'BOT', accessToken: 'private-token', passphrase: 'private-secret',
  trusted: {[reader]: {R: first}, '@elsewhere:test': {OTHER: next}}};
const machine = {
  identityKeys: {ed25519: {toBase64: () => self}, curve25519: {toBase64: () => selfCurve}},
  getDevice: async () => ({})
};
const lib = {DeviceId: class {}};
function device(user_id, device_id, fingerprint,
  curve = fingerprint === self ? selfCurve : randomBytes(32).toString('base64').slice(0, -1)) {
  const key = 'ed25519:' + device_id;
  const data = {algorithms: ['m.olm.v1.curve25519-aes-sha2', 'm.megolm.v1.aes-sha2'],
    device_id, keys: {['curve25519:' + device_id]: curve, [key]: fingerprint}, user_id};
  const signature = sign(null, Buffer.from(JSON.stringify(data)), signing.get(fingerprint || first));
  return {...data, signatures: {[user_id]: {[key]: signature.toString('base64').slice(0, -2)}},
    unsigned: {device_display_name: profile.accessToken}};
}

async function query(devices) {
  const keys = {[sender]: {BOT: device(sender, 'BOT', self)}, [reader]: devices};
  const state = {profile, managed: true, save: (_, data) => {
    const serialized = JSON.stringify(data);
    assert.ok(!serialized.includes(profile.accessToken) && !serialized.includes('@elsewhere:test'));
  }};
  return inventory(state, machine, lib, [sender, reader], keys);
}

test('only matching joined keys qualify, new and changed keys never inherit trust', async () => {
  const R = device(reader, 'R', first);
  const active = await query({R});
  assert.equal(trustedRecipients(profile, active).size, 1);
  const changed = await query({R: device(reader, 'R', next)});
  const added = await query({R, N: device(reader, 'N', next)});
  const retired = await query({N: device(reader, 'N', next)});
  for (const result of [changed, added, retired]) {
    assert.throws(() => trustedRecipients(profile, result), {code: 'TRUST'});
  }
  assert.equal(changed.devices[0].fingerprint, next);
  assert.ok(retired.devices.some(key => key.device === 'R' && key.absent));
  assert.equal(profile.trusted[reader].R, first);
  assert.throws(() => trustedRecipients({...profile, trusted: {}}, active), {code: 'TRUST'});
  assert.equal(trustedRecipients(profile, added, true).size, 2);
  assert.equal(trustedRecipients({...profile, trusted: {}}, added, true).size, 2);
  for (const result of [changed, retired]) {
    assert.throws(() => trustedRecipients(profile, result, true), {code: 'TRUST'});
  }
  for (const value of [false, 'true', undefined]) {
    assert.throws(() => trustedRecipients(profile, added, value), {code: 'TRUST'});
  }
  assert.deepEqual(profile.trusted[reader], {R: first});
});

test('missing keys and reflected secrets never qualify', async () => {
  const stale = device(reader, 'R', first);
  stale.signatures = {};
  const R = device(reader, 'R', first);
  const duplicate = device(reader, 'N', next, R.keys['curve25519:R']);
  for (const keys of [{}, {R: device(reader, 'R', '')}, {R: device(sender, 'R', first)},
    {R: stale}, {R, N: duplicate}, {R: device(reader, 'R', first, selfCurve)}]) {
    const result = await query(keys);
    assert.throws(() => trustedRecipients(profile, result), {code: 'KEYS'});
    assert.throws(() => trustedRecipients(profile, result, true), {code: 'KEYS'});
    assert.equal(result.devices[0].fingerprint, '');
  }
  await assert.rejects(query({[profile.accessToken]: device(reader, profile.accessToken, first)}),
    {code: 'KEYS'});
});
