'use strict';

const {Failure, ensure} = require('./state.cjs');

function safe(value, profile) {
  return typeof value === 'string' && value.length > 0 && value.length <= 255
    && !/[\p{Cc}\p{Cf}]/u.test(value)
    && ![profile.accessToken, profile.passphrase].some(secret => value.includes(secret));
}

function stored(profile, account) {
  return Object.hasOwn(profile.trusted ?? {}, account) ? profile.trusted[account] : {};
}

// Only the signed device keys are relevant. Never copy server display names, errors or
// arbitrary key-query responses into settings. The cache is for display, never authorization.
async function inventory(state, machine, lib, users, keys) {
  const {profile} = state;
  const {sender, device} = profile;
  const identity = machine.identityKeys.ed25519.toBase64();
  const devices = [];
  const targets = new Map();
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
      const valid = data?.user_id === account && data.device_id === id && curve
        && safe(ed, profile) && /^[A-Za-z0-9+/]{43}$/.test(ed);
      if (account === sender && id === device) {
        ensure(valid && ed === identity && curve === machine.identityKeys.curve25519.toBase64(),
          'ENCRYPTION');
        continue;
      }
      const known = valid && await machine.getDevice(user, new lib.DeviceId(id), 0);
      devices.push({account, device: id, fingerprint: known ? ed : ''});
      if (known) targets.set(JSON.stringify([account, id]), curve);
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

function trustedRecipients(profile, {devices, targets}) {
  for (const {account, device, fingerprint, absent} of devices) {
    ensure(!absent, 'TRUST');
    ensure(fingerprint, 'KEYS');
    const saved = stored(profile, account);
    ensure(Object.hasOwn(saved, device) && saved[device] === fingerprint, 'TRUST');
  }
  ensure(targets.size, 'KEYS');
  return targets;
}

module.exports = {inventory, trustedRecipients, missingSessions};
