'use strict';

const {Failure, ensure} = require('./state.cjs');
const {inventory, trustedRecipients, missingSessions} = require('./devices.cjs');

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

async function share(api, machine, lib, room, users, state, recipients) {
  const expected = trustedRecipients(state.profile, recipients);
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
      for (const [device, message] of Object.entries(devices)) {
        const key = JSON.stringify([user, device]);
        // An SDK cache can still contain the previous keys for a reused device ID.
        const curves = Object.keys(message.ciphertext ?? {});
        if (curves.length !== 1 || curves[0] !== expected.get(key)) {
          missingSessions(state, recipients, new Set([key]));
        }
        ensure(expected.delete(key), 'TRUST');
      }
    }
  }
  if (expected.size) missingSessions(state, recipients, expected);
  for (const request of requests) {
    await exchange(api, machine, request, 'sendToDevice/m.room.encrypted/'
      + encodeURIComponent(request.txnId), 'PUT');
  }
}

async function encryptedRoom(api, state, destination, members, content) {
  const lib = sdk();
  const {sender, device, room} = destination;
  const {passphrase} = state.profile;
  ensure(typeof passphrase === 'string' && passphrase.length >= 24, 'ENCRYPTION');
  let machine;
  try {
    const saved = state.read('identity');
    if (!saved) {
      const existing = await api('keys/query', 'POST', {device_keys: {[sender]: [device]}});
      ensure(existing.device_keys && !existing.device_keys[sender]?.[device]
        && !Object.keys(existing.failures ?? {}).length, 'ENCRYPTION');
    }
    state.prepareStore(saved);
    machine = await lib.OlmMachine.initialize(new lib.UserId(sender), new lib.DeviceId(device),
      state.store, passphrase, lib.StoreType.Sqlite);
    const identity = machine.identityKeys.ed25519.toBase64();
    ensure(!saved || saved === identity, 'ENCRYPTION');
    if (!saved) state.save('identity', identity);
    state.pin(identity);
    await sync(api, state, machine, lib);
    const users = members.map(id => new lib.UserId(id));
    await machine.updateTrackedUsers(users);
    const request = machine.queryKeysForUsers(users);
    const keys = await exchange(api, machine, request, 'keys/query');
    const recipients = await inventory(state, machine, lib, users, keys.device_keys);
    if (!content) return;
    const roomId = new lib.RoomId(room);
    await share(api, machine, lib, roomId, users, state, recipients);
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

module.exports = {encryptedRoom, sdk};
