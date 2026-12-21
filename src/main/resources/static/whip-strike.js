// Time, grip angle, grip joint, then two cubic curves from the joint to the tip.
// The loop travels down the lash until the tip reaches the impact point (0, 0).
const poses = [
  [0,   .2,  310, -50,  110, -90,  235, -230, 325, -170, 410, -115, 290, -60, 220, -115],
  [150, 1.1, 300, -130, 230, -265, 100, -210, 165, -110, 220, -25,  375, -95, 325, -165],
  [240, .3,  238, -110, 105, -150, 70,  -245,  25, -170, -20, -95,  120, -50, 165, -115],
  [320, -.4, 222, -67,  155, -40,  114, -108,  54, -65,   32, -49,   15, -20,   0,    0],
  [390, -.5, 230, -57,  164, -21,  125, -78,   57, -41,   27, -25,   15, -12,   0,    0],
  [520, -.1, 270, -90,  180, -80,  145, -182,  69, -126,  17, -88,   68, -23, 128,  -47],
  [720, .5,  320, -105, 196, -173, 216, -240, 303, -204, 390, -168,  320, -60, 225, -105]
];

function drawWhip(ctx, time) {
  const next = poses.findIndex(pose => pose[0] > time);
  const from = poses[next - 1];
  const to = poses[next];
  const fraction = (time - from[0]) / (to[0] - from[0]);
  const [, angle, x, y, ...curve] = from.map((value, i) => value + (to[i] - value) * fraction);

  function stroke(path, width, color) {
    ctx.strokeStyle = color;
    ctx.lineWidth = width;
    ctx.stroke(path);
  }

  const lash = new Path2D();
  lash.moveTo(x, y);
  lash.bezierCurveTo(...curve.slice(0, 6));
  const thong = new Path2D(lash);
  lash.bezierCurveTo(...curve.slice(6));
  ctx.lineCap = "round";
  stroke(lash, 9, "#fff4dc");
  stroke(thong, 15, "#fff4dc");
  stroke(lash, 6, "#391d17");
  stroke(thong, 12, "#391d17");
  stroke(thong, 7, "#a54f27");
  stroke(lash, 2, "#f3ae61");

  ctx.save();
  ctx.translate(x, y);
  ctx.rotate(angle);
  const grip = new Path2D("M0 0H94");
  stroke(grip, 26, "#fff4dc");
  stroke(grip, 23, "#321914");
  stroke(grip, 16, "#914425");
  ctx.lineCap = "butt";
  ctx.setLineDash([5, 6]);
  stroke(grip, 16, "#55271a");
  ctx.setLineDash([]);
  stroke(new Path2D("M0 0h9M85 0h9"), 24, "#efaa43");
  stroke(new Path2D("M0 -5H94"), 3, "#ffdc9380");
  ctx.restore();
}

function drawImpact(ctx, time) {
  if (time < 320 || time > 520) return;
  const fade = (520 - time) / 200;
  ctx.globalAlpha = fade;
  ctx.scale(1.4 - fade * .6, 1.4 - fade * .6);
  const burst = new Path2D("M-44 -22L-9 -11L-4 -42L7 -12L31 -23L15 0L43 12L9 11"
    + "L5 41L-7 15L-34 31L-18 5L-48 4L-16 -3Z");
  ctx.strokeStyle = "#c45216";
  ctx.lineWidth = 4;
  ctx.lineJoin = "round";
  ctx.stroke(burst);
  ctx.fillStyle = "#ffdb57";
  ctx.fill(burst);
  ctx.fillStyle = "#fff";
  ctx.fill(new Path2D("M-24 -10L-3 -6L0 -21L5 -5L20 5L4 4L1 21L-4 6L-17 12L-8 0Z"));
}

function aim(canvas, bounds, offset) {
  const x = bounds.left + (offset?.x ?? bounds.width / 2);
  const y = bounds.top + (offset?.y ?? bounds.height / 2);
  const right = innerWidth - x;
  const below = innerHeight - y;
  const scale = Math.min(1, Math.max(right, x) / 440, Math.max(below, y) / 260);
  const sx = right >= x ? scale : -scale;
  const sy = y >= 240 * scale ? scale : -scale;
  canvas.style.transform = `translate(${x - 60}px, ${y - 260}px) scale(${sx}, ${sy})`;
}

export function strike(bubble, event) {
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  // Keep the hit relative to the card during scrolling. Keyboard clicks use the centre.
  const initial = event?.detail ? bubble.parentElement.getBoundingClientRect() : null;
  const offset = initial
    ? { x: event.clientX - initial.left, y: event.clientY - initial.top }
    : null;
  const canvas = document.createElement("canvas");
  canvas.className = "whip-strike";
  canvas.setAttribute("aria-hidden", "true");
  canvas.width = 1000;
  canvas.height = 640;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;
  document.body.append(canvas);
  const start = performance.now();
  function frame(now) {
    const time = Math.max(0, now - start);
    // Polling may have moved the bubble to a replacement card since the last frame.
    const bounds = bubble.parentElement?.getBoundingClientRect();
    if (time >= poses.at(-1)[0] || !bounds?.width) {
      canvas.remove();
      return;
    }
    aim(canvas, bounds, offset);
    ctx.setTransform(2, 0, 0, 2, 120, 520);
    ctx.clearRect(-60, -260, 500, 320);
    ctx.globalAlpha = Math.min(1, time / 65, (720 - time) / 180);
    drawWhip(ctx, time);
    drawImpact(ctx, time);
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
}
