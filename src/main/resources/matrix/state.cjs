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
    this.managed = managed;
    // An independent receipt survives the loss of the whole SDK state directory.
    fs.mkdirSync(this.dir, {recursive: true, mode: 0o700});
    checkPrivate(this.dir);
    this.pinFile = managed ? 'identity' : 'identity-' + device;
    this.pinned = fs.existsSync(path.join(root, this.pinFile));
    if (this.pinned) {
      const pinned = this.read(this.pinFile, root);
      ensure(pinned && this.read('identity') === pinned, 'ENCRYPTION');
    }
    const account = [homeserver, sender, device];
    const owner = this.read('owner');
    if (!owner) this.save('owner', account);
    else ensure(JSON.stringify(owner) === JSON.stringify(account), 'AUTH');
    this.store = path.join(this.dir, 'crypto');
    const until = this.read('retryAt');
    if (until > Date.now()) throw new Failure('LIMIT', until);
  }

  prepareStore(identity) {
    if (identity) {
      // OlmMachine.initialize also creates stores. Never let it replace a lost database.
      const database = path.join(this.store, 'matrix-sdk-crypto.sqlite3');
      ensure(fs.existsSync(this.store), 'ENCRYPTION');
      checkPrivate(this.store);
      ensure(fs.existsSync(database) && fs.statSync(database).size > 0, 'ENCRYPTION');
      checkPrivate(database);
    } else {
      ensure(!fs.existsSync(this.store) && !this.read('since'), 'ENCRYPTION');
      fs.mkdirSync(this.store, {mode: 0o700});
      checkPrivate(this.store);
    }
  }

  pin(identity) {
    if (!this.pinned) this.save(this.pinFile, identity, path.dirname(this.dir));
  }

  read(name, dir = this.dir) {
    const file = path.join(dir, name);
    if (!fs.existsSync(file)) return null;
    checkPrivate(file);
    return JSON.parse(fs.readFileSync(file, 'utf8'));
  }

  save(name, value, dir = this.dir) {
    const temp = path.join(dir, randomUUID());
    fs.writeFileSync(temp, JSON.stringify(value), {flag: 'wx', mode: 0o600, flush: true});
    fs.renameSync(temp, path.join(dir, name));
  }

  remove(name) {
    fs.rmSync(path.join(this.dir, name), {force: true});
  }

  room(room, encryption) {
    const key = createHash('sha256').update(room).digest('hex');
    const marker = 'encrypted-' + key;
    const backup = this.managed ? marker : 'encrypted-' + this.profile.device + '-' + key;
    this.inventory = 'devices-' + key;
    if (encryption) {
      this.save(backup, true, path.dirname(this.dir));
      this.save(marker, true);
      ensure(encryption.content?.algorithm === 'm.megolm.v1.aes-sha2', 'ENCRYPTION');
    } else {
      ensure(!fs.existsSync(path.join(this.dir, marker))
        && !fs.existsSync(path.join(this.dir, this.inventory))
        && !fs.existsSync(path.join(path.dirname(this.dir), backup))
        && Array.isArray(this.profile.plainRooms)
        && this.profile.plainRooms.includes(room), 'ROOM');
    }
  }
}

module.exports = {DeviceState, Failure, ensure};
