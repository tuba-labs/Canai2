'use strict';

const {Failure, ensure} = require('./state.cjs');

function sdk() {
  try {
    ensure(require('@matrix-org/matrix-sdk-crypto-nodejs/package.json').version === '0.8.0', 'SETUP');
    return require('@matrix-org/matrix-sdk-crypto-nodejs');
  } catch {
    throw new Failure('SETUP');
  }
}

async function sync(api, state, machine, lib) {
  const filter = {room: {rooms: []}, presence: {types: []}, account_data: {types: []}};
  const params = new URLSearchParams({timeout: '0', filter: JSON.stringify(filter)});
  const since = state.read('since');
  if (since) params.set('since', since);
  const result = await api('sync?' + params);
  ensure(typeof result.next_batch === 'string' && result.next_batch, 'KEYS');
  const users = ids => (ids ?? []).map(id => new lib.UserId(id));
  const lists = new lib.DeviceLists(users(result.device_lists?.changed),
    users(result.device_lists?.left));
  await machine.receiveSyncChanges(JSON.stringify(result.to_device?.events ?? []), lists,
    result.device_one_time_keys_count ?? {}, result.device_unused_fallback_key_types ?? []);
  state.save('since', result.next_batch);
  // No incoming chat, automatic key forwarding, verification conversations or backup requests.
  for (const request of await machine.outgoingRequests()) {
    if (request.type === lib.RequestType.KeysUpload) {
      await exchange(api, machine, request, 'keys/upload');
    }
  }
}

async function exchange(api, machine, request, endpoint, method = 'POST') {
  const response = await api(endpoint, method, JSON.parse(request.body), 'KEYS');
  ensure(!Object.keys(response.failures ?? {}).length, 'KEYS');
  ensure(await machine.markRequestAsSent(request.id, request.type, JSON.stringify(response)), 'KEYS');
  return response;
}

async function recipients(api, machine, lib, users, {sender, device}, trusted) {
  const query = machine.queryKeysForUsers(users);
  const result = await exchange(api, machine, query, 'keys/query');
  const expected = new Set();
  for (const user of users) {
    const id = user.toString();
    const devices = result.device_keys?.[id];
    ensure(devices && Object.keys(devices).length, 'KEYS');
    if (id === sender) ensure(Object.hasOwn(devices, device), 'KEYS');
    for (const [key, data] of Object.entries(devices)) {
      const fingerprint = data.keys?.['ed25519:' + key];
      ensure(data.user_id === id && data.device_id === key && fingerprint
        && data.keys['curve25519:' + key], 'KEYS');
      if (id === sender && key === device) {
        ensure(fingerprint === machine.identityKeys.ed25519.toBase64(), 'ENCRYPTION');
        ensure(data.keys['curve25519:' + key] === machine.identityKeys.curve25519.toBase64(),
          'ENCRYPTION');
        continue;
      }
      ensure(trusted?.[id]?.[key] === fingerprint, 'TRUST');
      ensure(await machine.getDevice(user, new lib.DeviceId(key), 0), 'KEYS');
      expected.add(JSON.stringify([id, key]));
    }
  }
  ensure(expected.size, 'KEYS');
  return expected;
}

async function share(api, machine, lib, room, users, expected) {
  const claim = await machine.getMissingSessions(users);
  if (claim) await exchange(api, machine, claim, 'keys/claim');
  const settings = new lib.EncryptionSettings();
  settings.algorithm = lib.EncryptionAlgorithm.MegolmV1AesSha2;
  settings.sharingStrategy = lib.CollectStrategy.ErrorOnVerifiedUserProblem;
  settings.historyVisibility = lib.HistoryVisibility.Joined;
  // Rotate for each announcement so every target can be checked before releasing any key.
  settings.rotationPeriodMessages = 1n;
  const requests = await machine.shareRoomKey(room, users, settings);
  for (const request of requests) {
    ensure(request.eventType === 'm.room.encrypted', 'KEYS');
    for (const [user, devices] of Object.entries(JSON.parse(request.body).messages)) {
      for (const device of Object.keys(devices)) {
        ensure(expected.delete(JSON.stringify([user, device])), 'TRUST');
      }
    }
  }
  ensure(!expected.size, 'KEYS');
  for (const request of requests) {
    await exchange(api, machine, request, 'sendToDevice/m.room.encrypted/'
      + encodeURIComponent(request.txnId), 'PUT');
  }
}

async function encrypt(api, state, destination, members, content) {
  const lib = sdk();
  const {sender, device, room} = destination;
  const {passphrase, trusted} = state.profile;
  ensure(typeof passphrase === 'string' && passphrase.length >= 24, 'ENCRYPTION');
  let machine;
  try {
    state.prepareStore();
    machine = await lib.OlmMachine.initialize(new lib.UserId(sender), new lib.DeviceId(device),
      state.store, passphrase, lib.StoreType.Sqlite);
    const identity = machine.identityKeys.ed25519.toBase64();
    const saved = state.read('identity');
    if (!saved) {
      const existing = await api('keys/query', 'POST', {device_keys: {[sender]: [device]}});
      ensure(existing.device_keys && !existing.device_keys[sender]?.[device]
        && !Object.keys(existing.failures ?? {}).length, 'ENCRYPTION');
      state.save('identity', identity);
    }
    ensure(!saved || saved === identity, 'ENCRYPTION');
    await sync(api, state, machine, lib);
    const users = members.map(id => new lib.UserId(id));
    await machine.updateTrackedUsers(users);
    const expected = await recipients(api, machine, lib, users, destination, trusted);
    const roomId = new lib.RoomId(room);
    await share(api, machine, lib, roomId, users, expected);
    const payload = JSON.parse(await machine.encryptRoomEvent(roomId, 'm.room.message',
      JSON.stringify(content)));
    ensure(payload.algorithm === 'm.megolm.v1.aes-sha2' && payload.ciphertext, 'ENCRYPTION');
    if (content['m.relates_to']) payload['m.relates_to'] = content['m.relates_to'];
    return payload;
  } catch (error) {
    if (error instanceof Failure) throw error;
    throw new Failure('ENCRYPTION');
  } finally {
    machine?.close();
  }
}

module.exports = {encrypt, sdk};
