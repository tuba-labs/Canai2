// One oscillator per chime. Schedule both pitch and envelope on the audio clock
// so background timer throttling can't stretch the pauses between notes.
const chimes = {
  investigation_answer: [880, 1318],
  ticket_goes_need_input: [659, 440],
  ticket_goes_manual_test: [523, 659, 784]
};

export function soundPlayer(AudioContext) {
  let context;
  let deployment;

  function audioContext() {
    if (!context || context.state === "closed") context = new AudioContext();
    return context;
  }

  async function decode(bytes) {
    const clip = await audioContext().decodeAudioData(bytes);
    if (!clip.duration || clip.duration > 5) throw new Error("Choose a clip up to 5 seconds.");
    return clip;
  }

  async function load(sound, signal) {
    if (sound === "deploy_now") {
      if (!deployment) {
        const response = await fetch(new URL("deploy-now.mp3", import.meta.url), { signal });
        if (!response.ok) throw new Error("Deployment sound unavailable");
        deployment = await decode(await response.arrayBuffer());
      }
      return deployment;
    }
    if (sound?.audio) {
      const bytes = Uint8Array.from(atob(sound.audio), character => character.charCodeAt(0));
      return decode(bytes.buffer);
    }
  }

  async function prepare(sound) {
    const audio = audioContext();
    // Resume during the gesture. Bound both autoplay permission and decoding
    // before competing with other tabs for the playback lock.
    const controller = new AbortController();
    let timeout;
    try {
      const ready = audio.state === "running" ? undefined : audio.resume();
      const [, buffer] = await Promise.race([
        Promise.all([ready, load(sound, controller.signal)]),
        new Promise((_, reject) => {
          timeout = setTimeout(() => { controller.abort(); reject(); }, 1500);
        })
      ]);
      return buffer;
    } finally {
      clearTimeout(timeout);
    }
  }

  function chime(audio, notes, start) {
    const oscillator = audio.createOscillator();
    const volume = audio.createGain();
    oscillator.connect(volume).connect(audio.destination);
    notes.forEach((frequency, index) => {
      const time = start + index * .15;
      oscillator.frequency.setValueAtTime(frequency, time);
      volume.gain.setValueAtTime(0, time);
      volume.gain.linearRampToValueAtTime(.12, time + .008);
      volume.gain.exponentialRampToValueAtTime(.0001, time + .14);
    });
    return oscillator;
  }

  function play(type, buffer) {
    return new Promise((resolve, reject) => {
      if (context.state !== "running") return reject();
      const audio = context;
      const start = audio.currentTime;
      const source = buffer ? audio.createBufferSource() : chime(audio, chimes[type], start);
      if (buffer) {
        source.buffer = buffer;
        source.connect(audio.destination);
      }
      function interrupted() {
        if (audio.state === "running") return;
        source.disconnect();
        audio.removeEventListener("statechange", interrupted);
        reject();
      }
      source.onended = () => {
        audio.removeEventListener("statechange", interrupted);
        resolve();
      };
      source.start(start);
      if (!buffer) source.stop(start + chimes[type].length * .15);
      audio.addEventListener("statechange", interrupted);
    });
  }

  return { prepare, play, decode };
}
