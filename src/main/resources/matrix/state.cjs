'use strict';

const fs = require('node:fs');
const path = require('node:path');
const {randomUUID, createHash} = require('node:crypto');

class Failure extends Error {
  constructor(code, retryAt = 0) {
    super(code);
    this.code = code;
    this.retryAt = retryAt;
  }
}

function ensure(condition, code) {
  if (!condition) throw new Failure(code);
}

function checkPrivate(file) {
  const stat = fs.lstatSync(file);
  ensure(!stat.isSymbolicLink() && (stat.isDirectory() || stat.isFile() && stat.nlink === 1)
    && (process.platform === 'win32' || !(stat.mode & 0o077)), 'SETUP');
}

// One private device per SDK store. Only advance the cursor after processing its key changes.
class DeviceState {
  constructor(root, {homeserver, sender, device}, managed = false) {
    ensure(/^[A-Za-z0-9_-]{1,128}$/.test(device), 'SETUP');
    checkPrivate(root);
    const file = path.join(root, managed ? 'session.json' : 'device-' + device + '.json');
    checkPrivate(file);
    this.profile = JSON.parse(fs.readFileSync(file, 'utf8'));
    const p = this.profile;
    if (managed) {
      ensure(p.id === path.basename(root) && 'board-' + p.board === path.basename(path.dirname(root)),
        'MATRIX_STORAGE');
    }
    ensure(p.homeserver === homeserver && p.sender === sender && p.device === device
      && typeof p.accessToken === 'string' && /^\S+$/.test(p.accessToken), 'AUTH');
    this.dir = path.join(root, 'state-' + device);
    fs.mkdirSync(this.dir, {recursive: true, mode: 0o700});
    checkPrivate(this.dir);
    const account = [homeserver, sender, device];
    const owner = this.read('owner');
    if (!owner) this.save('owner', account);
    else ensure(JSON.stringify(owner) === JSON.stringify(account), 'AUTH');
    this.store = path.join(this.dir, 'crypto');
    const until = this.read('retryAt');
    if (until > Date.now()) throw new Failure('LIMIT', until);
  }

  prepareStore() {
    fs.mkdirSync(this.store, {recursive: true, mode: 0o700});
    checkPrivate(this.store);
  }

  read(name) {
    const file = path.join(this.dir, name);
    if (!fs.existsSync(file)) return null;
    checkPrivate(file);
    return JSON.parse(fs.readFileSync(file, 'utf8'));
  }

  save(name, value) {
    const temp = path.join(this.dir, randomUUID());
    fs.writeFileSync(temp, JSON.stringify(value), {flag: 'wx', mode: 0o600, flush: true});
    fs.renameSync(temp, path.join(this.dir, name));
  }

  remove(name) {
    fs.rmSync(path.join(this.dir, name), {force: true});
  }

  room(room, encryption) {
    const marker = 'encrypted-' + createHash('sha256').update(room).digest('hex');
    if (encryption) {
      this.save(marker, true);
      ensure(encryption.content?.algorithm === 'm.megolm.v1.aes-sha2', 'ENCRYPTION');
    } else {
      ensure(!this.read(marker) && Array.isArray(this.profile.plainRooms)
        && this.profile.plainRooms.includes(room), 'ROOM');
    }
  }
}

module.exports = {DeviceState, Failure, ensure};
