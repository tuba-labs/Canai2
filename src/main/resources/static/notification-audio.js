// One oscillator per chime. Schedule both pitch and envelope on the audio clock
// so background timer throttling can't stretch the pauses between notes.
const chimes = {
  investigation_answer: [880, 1318],
  ticket_goes_need_input: [659, 440],
  ticket_goes_manual_test: [523, 659, 784]
};

export function soundPlayer(AudioContext) {
  let context;

  async function prepare() {
    if (!context || context.state === "closed") context = new AudioContext();
    if (context.state === "running") return;
    // Autoplay restrictions can leave resume() pending until a future gesture.
    // Never schedule a sound on a suspended context.
    let timeout;
    try {
      await Promise.race([context.resume(), new Promise((_, reject) => {
        timeout = setTimeout(reject, 1500);
      })]);
    } finally {
      clearTimeout(timeout);
    }
  }

  function play(type) {
    return new Promise((resolve, reject) => {
      if (context.state !== "running") return reject();
      const audio = context;
      const oscillator = audio.createOscillator();
      const volume = audio.createGain();
      oscillator.connect(volume).connect(audio.destination);
      const start = audio.currentTime;
      const notes = chimes[type];
      notes.forEach((frequency, index) => {
        const time = start + index * .15;
        oscillator.frequency.setValueAtTime(frequency, time);
        volume.gain.setValueAtTime(0, time);
        volume.gain.linearRampToValueAtTime(.12, time + .008);
        volume.gain.exponentialRampToValueAtTime(.0001, time + .14);
      });
      function interrupted() {
        if (audio.state === "running") return;
        oscillator.disconnect();
        audio.removeEventListener("statechange", interrupted);
        reject();
      }
      oscillator.onended = () => {
        audio.removeEventListener("statechange", interrupted);
        resolve();
      };
      oscillator.start(start);
      oscillator.stop(start + notes.length * .15);
      audio.addEventListener("statechange", interrupted);
    });
  }

  return { prepare, play };
}
