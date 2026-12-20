'use strict';

const {createPublicKey, verify} = require('node:crypto');
const {Failure, ensure} = require('./state.cjs');

function safe(value, profile) {
  return typeof value === 'string' && value.length > 0 && value.length <= 255
    && !/[\p{Cc}\p{Cf}]/u.test(value)
    && ![profile.accessToken, profile.passphrase].some(secret => value.includes(secret));
}

function stored(profile, account) {
  return Object.hasOwn(profile.trusted ?? {}, account) ? profile.trusted[account] : {};
}

// getDevice can return a cached device after the SDK rejects a new signature.
// Verify the live signed JSON as well, excluding the two unsigned top-level fields.
function canonical(value) {
  if (Array.isArray(value)) return '[' + value.map(canonical).join(',') + ']';
  if (value === null || typeof value !== 'object') return JSON.stringify(value);
  const names = Object.keys(value).sort((a, b) => Buffer.compare(Buffer.from(a), Buffer.from(b)));
  return '{' + names.map(key => JSON.stringify(key) + ':' + canonical(value[key])).join(',') + '}';
}

function signedDevice(data, ed, curve) {
  const {signatures, unsigned, ...signed} = data;
  const signature = signatures?.[data.user_id]?.['ed25519:' + data.device_id];
  if (data.device_id === '*' || data.dehydrated || !Array.isArray(data.algorithms)
      || !data.algorithms.includes('m.olm.v1.curve25519-aes-sha2')
      || !data.algorithms.includes('m.megolm.v1.aes-sha2')
      || typeof signature !== 'string' || !/^[A-Za-z0-9+/]{86}$/.test(signature)
      || ![ed, curve].every(key => typeof key === 'string' && /^[A-Za-z0-9+/]{43}$/.test(key)
        && Buffer.from(key, 'base64').toString('base64') === key + '=')) return false;
  const key = createPublicKey({format: 'jwk', key: {kty: 'OKP', crv: 'Ed25519',
    x: Buffer.from(ed, 'base64').toString('base64url')}});
  return verify(null, Buffer.from(canonical(signed)), key, Buffer.from(signature, 'base64'));
}

// Only the signed device keys are relevant. Never copy server display names, errors or
// arbitrary key-query responses into settings. The cache is for display, never authorization.
async function inventory(state, machine, lib, users, keys) {
  const {profile} = state;
  const {sender, device} = profile;
  const identity = machine.identityKeys.ed25519.toBase64();
  const devices = [];
  const targets = new Map();
  const curves = new Map();
  for (const user of users) {
    const account = user.toString();
    ensure(safe(account, profile) && /^@[^:\s]+:\S+$/.test(account), 'KEYS');
    const current = keys?.[account] ?? {};
    const saved = stored(profile, account);
    if (account === sender) ensure(Object.hasOwn(current, device), 'ENCRYPTION');
    if (!Object.keys(current).length) devices.push({account, device: '', fingerprint: ''});
    for (const [id, data] of Object.entries(current)) {
      ensure(safe(id, profile), 'KEYS');
      const ed = data?.keys?.['ed25519:' + id];
      const curve = data?.keys?.['curve25519:' + id];
      const valid = data?.user_id === account && data.device_id === id
        && safe(ed, profile) && signedDevice(data, ed, curve);
      if (account === sender && id === device) {
        ensure(valid && ed === identity && curve === machine.identityKeys.curve25519.toBase64(),
          'ENCRYPTION');
        continue;
      }
      const known = valid && await machine.getDevice(user, new lib.DeviceId(id), 0);
      const entry = {account, device: id, fingerprint: known ? ed : ''};
      devices.push(entry);
      if (known) {
        if (curves.has(curve) || curve === machine.identityKeys.curve25519.toBase64()) {
          entry.fingerprint = '';
          if (curves.has(curve)) curves.get(curve).fingerprint = '';
        }
        curves.set(curve, entry);
        targets.set(JSON.stringify([account, id]), curve);
      }
    }
    for (const id of Object.keys(saved)) {
      if (!Object.hasOwn(current, id)) {
        ensure(safe(id, profile), 'KEYS');
        devices.push({account, device: id, fingerprint: '', absent: true});
      }
    }
  }
  if (state.managed) state.save(state.inventory, {identity, checked: Date.now(), devices});
  return {identity, devices, targets};
}

function missingSessions(state, {identity, devices}, missing) {
  if (state.managed) {
    for (const entry of devices) {
      entry.missingSession = missing.has(JSON.stringify([entry.account, entry.device]));
    }
    state.save(state.inventory, {identity, checked: Date.now(), devices});
  }
  throw new Failure('KEYS');
}

function trustedRecipients(profile, {devices, targets}, trustAllDevices) {
  for (const {account, device, fingerprint, absent} of devices) {
    ensure(!absent, 'TRUST');
    ensure(fingerprint, 'KEYS');
    const saved = stored(profile, account);
    if (Object.hasOwn(saved, device)) ensure(saved[device] === fingerprint, 'TRUST');
    else ensure(trustAllDevices === true, 'TRUST');
  }
  ensure(targets.size, 'KEYS');
  return targets;
}

module.exports = {inventory, trustedRecipients, missingSessions};
