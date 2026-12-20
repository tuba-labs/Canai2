'use strict';

const fs = require('node:fs');
const {DeviceState, Failure, ensure} = require('./state.cjs');
const {client, inspect} = require('./api.cjs');
const {encryptedRoom} = require('./crypto.cjs');

async function checkParent(api, base, parent, {room, sender}) {
  const event = await api(base + '/event/' + encodeURIComponent(parent), 'GET', null, 'PARENT');
  ensure(event.event_id === parent && event.room_id === room && event.sender === sender
    && ['m.room.message', 'm.room.encrypted'].includes(event.type), 'PARENT');
  ensure(!event.unsigned?.redacted_because, 'MISSING_PARENT');
  ensure(event.content?.body || event.content?.ciphertext, 'PARENT');
}

async function send({destination, transaction, body, parent, review, trustAllDevices}, state, transport) {
  const api = client(state, transport);
  const base = 'rooms/' + encodeURIComponent(destination.room);
  const {type, members} = await inspect(api, state, destination, base);
  const encrypted = type === 'm.room.encrypted';
  if (review) {
    if (encrypted) {
      await encryptedRoom(api, state, destination, members);
      return {code: 'ENCRYPTED'};
    }
    await confirmPlain(api, state, destination, base);
    return {code: 'PLAIN'};
  }
  const marker = 'attempt-' + transaction;
  const attempted = state.read(marker);
  // After a lost PUT acknowledgement the parent might have changed. Recover the same
  // transaction on the same endpoint before considering a standalone replacement.
  if (attempted) {
    ensure(attempted === type, 'ROOM');
  } else if (parent) {
    await checkParent(api, base, parent, destination);
  }
  const content = {msgtype: 'm.text', body};
  if (parent) content['m.relates_to'] = {'m.in_reply_to': {event_id: parent}};
  if (!encrypted) await confirmPlain(api, state, destination, base);
  const payload = encrypted
    ? await encryptedRoom(api, state, destination, members, content, trustAllDevices) : content;
  state.save(marker, type);
  let result;
  try {
    result = await api(base + '/send/' + type + '/' + transaction, 'PUT', payload);
  } catch (error) {
    if (!attempted && error instanceof Failure && error.code !== 'NETWORK') state.remove(marker);
    throw error;
  }
  ensure(typeof result.event_id === 'string' && /^\$\S{1,1024}$/.test(result.event_id), 'NETWORK');
  for (const secret of [state.profile.accessToken, state.profile.passphrase]) {
    ensure(!secret || !result.event_id.includes(secret), 'NETWORK');
  }
  state.remove(marker);
  return {code: encrypted ? 'ENCRYPTED' : 'PLAIN', event: result.event_id};
}

// Recheck immediately before sending. Only a Matrix state-key miss permits plaintext.
async function confirmPlain(api, state, destination, base) {
  const current = await api(base + '/state/m.room.encryption', 'GET', null, 'ROOM');
  if (current) {
    state.room(destination.room, {content: current});
    throw new Failure('ROOM');
  }
}

async function run(request, root = process.cwd(), transport = fetch) {
  try {
    const state = new DeviceState(root, request.destination, request.managed);
    return await send(request, state, transport);
  } catch (error) {
    return error instanceof Failure ? {code: error.code, retryAt: error.retryAt} : {code: 'SETUP'};
  }
}

if (require.main === module) {
  process.umask(0o077);
  run(JSON.parse(fs.readFileSync(0, 'utf8'))).then(reply => process.stdout.write(JSON.stringify(reply)));
}
module.exports = {run};
