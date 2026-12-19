import assert from "node:assert/strict";
import test from "node:test";
import { soundPlayer } from "../../main/resources/static/notification-audio.js";

class Audio extends EventTarget {
  state = "suspended";
  currentTime = 10;
  notes = [];
  async resume() { this.state = "running"; }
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
