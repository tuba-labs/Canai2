'use strict';

const {test} = require('node:test');
const assert = require('node:assert/strict');
const {inventory, trustedRecipients} = require('../../main/resources/matrix/devices.cjs');

const sender = '@sender:test';
const reader = '@reader:test';
const self = 'S'.repeat(43);
const first = 'R'.repeat(43);
const next = 'N'.repeat(43);
const profile = {sender, device: 'BOT', accessToken: 'private-token', passphrase: 'private-secret',
  trusted: {[reader]: {R: first}, '@elsewhere:test': {OTHER: next}}};
const machine = {
  identityKeys: {ed25519: {toBase64: () => self}, curve25519: {toBase64: () => 'curve'}},
  getDevice: async () => ({})
};
const lib = {DeviceId: class {}};
function device(user_id, device_id, fingerprint) {
  return {user_id, device_id, keys: {['ed25519:' + device_id]: fingerprint,
    ['curve25519:' + device_id]: 'curve'}, unsigned: {device_display_name: profile.accessToken}};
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
});

test('missing keys and reflected secrets never qualify', async () => {
  for (const keys of [{}, {R: device(reader, 'R', '')}, {R: device(sender, 'R', first)}]) {
    const result = await query(keys);
    assert.throws(() => trustedRecipients(profile, result), {code: 'KEYS'});
    assert.equal(result.devices[0].fingerprint, '');
  }
  await assert.rejects(query({[profile.accessToken]: device(reader, profile.accessToken, first)}),
    {code: 'KEYS'});
});
