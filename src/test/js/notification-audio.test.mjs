import assert from "node:assert/strict";
import test from "node:test";
import { soundPlayer } from "../../main/resources/static/notification-audio.js";

class Audio extends EventTarget {
  state = "suspended";
  currentTime = 10;
  notes = [];
  async resume() { this.state = "running"; }
  async decodeAudioData(bytes) {
    this.bytes = [...new Uint8Array(bytes)];
    return { duration: this.duration ?? 1 };
  }
  createBufferSource() {
    this.source = {
      connect() {},
      disconnect: () => { this.disconnected = true; },
      start: time => { this.start = time; }
    };
    return this.source;
  }
  createGain() {
    return {
      gain: { setValueAtTime() {}, linearRampToValueAtTime() {}, exponentialRampToValueAtTime() {} },
      connect() {}
    };
  }
  createOscillator() {
    this.oscillator = {
      frequency: { setValueAtTime: frequency => this.notes.push(frequency) },
      connect: node => node,
      disconnect: () => { this.disconnected = true; },
      start: time => { this.start = time; },
      stop: time => { this.end = time; }
    };
    return this.oscillator;
  }
}

test("the deployment MP3 is decoded before playback and held until audio finishes", async t => {
  const audio = new Audio();
  const player = soundPlayer(function () { return audio; });
  const request = t.mock.method(globalThis, "fetch", async url => {
    assert.ok(url.pathname.endsWith("/deploy-now.mp3"));
    return new Response(Uint8Array.of(1, 2, 3));
  });
  const clip = await player.prepare("deploy_now");
  assert.deepEqual(audio.bytes, [1, 2, 3]);
  assert.equal(audio.start, undefined);
  let finished = false;
  const playback = player.play("deploy_now", clip).then(() => { finished = true; });
  await Promise.resolve();
  assert.equal(audio.source.buffer, clip);
  assert.equal(finished, false);
  audio.source.onended();
  await playback;
  assert.equal(finished, true);
  assert.equal(await player.prepare("deploy_now"), clip);
  assert.equal(request.mock.callCount(), 1);
});

test("custom audio uses local bytes, rejects long clips and disconnects on interruption", async () => {
  const audio = new Audio();
  const player = soundPlayer(function () { return audio; });
  const custom = { name: "mine.wav", audio: "BwI=" };
  const clip = await player.prepare(custom);
  assert.deepEqual(audio.bytes, [7, 2]);
  const result = player.play(custom, clip);
  audio.state = "suspended";
  audio.dispatchEvent(new Event("statechange"));
  await assert.rejects(result);
  assert.equal(audio.disconnected, true);
  audio.duration = 5.1;
  await assert.rejects(player.prepare(custom), /5 seconds/);
});

test("short distinct patterns finish on the audio clock", async () => {
  const patterns = new Set();
  for (const type of ["investigation_answer", "ticket_goes_need_input", "ticket_goes_manual_test"]) {
    const audio = new Audio();
    const player = soundPlayer(function () { return audio; });
    await player.prepare();
    let done = false;
    const result = player.play(type).then(() => { done = true; });
    await Promise.resolve();
    assert.equal(done, false);
    assert.ok(audio.end > audio.start && audio.end - audio.start < .5);
    patterns.add(audio.notes.join(","));
    audio.oscillator.onended();
    await result;
  }
  assert.equal(patterns.size, 3);
});

test("do not queue sound while suspended or leave audio connected after interruption", async () => {
  const audio = new Audio();
  const player = soundPlayer(function () { return audio; });
  await player.prepare();
  const result = player.play("investigation_answer");
  audio.state = "suspended";
  audio.dispatchEvent(new Event("statechange"));
  await assert.rejects(result);
  assert.equal(audio.disconnected, true);
  await assert.rejects(player.play("ticket_goes_manual_test"));
  assert.equal(audio.notes.length, 2);
});
