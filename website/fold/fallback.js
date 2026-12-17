// Canvas projects the chassis. CSS projects the glass with the same perspective
// so the Home screen stays sharp on devices without WebGL.
const stage = document.querySelector('.fold-stage');
const base = document.querySelector('#base'),
  lid = document.querySelector('#lid');
const displays = [...stage.querySelectorAll('.glass')];
const { cos, sin, abs, min, max } = Math;
const W = 161.4 / 2,
  H = 123.9 / 2,
  zFace = -0.35,
  zBack = -4.85;
const ease = (t) => t * t * (3 - 2 * t);
const dpr = 1.65;
for (const c of [base, lid]) {
  c.width = 760 * dpr;
  c.height = 640 * dpr;
  c.getContext('2d').scale(dpr, dpr);
}
function paint(ctx, pts, color, edge, width = 1) {
  ctx.beginPath();
  for (let j = 0; j < pts.length; j++) ctx.lineTo(pts[j][0], pts[j][1]);
  ctx.closePath();
  if (color) {
    ctx.fillStyle = color;
    ctx.fill();
  }
  if (edge) {
    ctx.lineJoin = 'round';
    ctx.strokeStyle = edge;
    ctx.lineWidth = width;
    ctx.stroke();
  }
}
function gradient(ctx, a, b, stops) {
  const g = ctx.createLinearGradient(a[0], a[1], b[0], b[1]);
  for (const [at, color] of stops) g.addColorStop(at, color);
  return g;
}
// Rims have square inside corners where the two screens meet.
function ring(inset, z) {
  const radii = [1.45, 8.8, 8.8, 1.45];
  let points = [];
  for (let side = 0; side < 4; side++) {
    const r = max(0.2, radii[side] - inset),
      xc = side === 1 || side === 2 ? W - inset - r : inset + r;
    const yc = side < 2 ? -H + r + inset : H - r - inset;
    for (let j = 0; j <= 12; j++) {
      const t = ((side - 2 + j / 12) * Math.PI) / 2;
      points.push([xc + r * cos(t), yc + r * sin(t), z, t]);
    }
  }
  return points;
}
const profile = [
  ring(0.86, zBack),
  ring(0.28, zBack + 0.17),
  ring(0, zBack + 0.66),
  ring(0, zFace - 0.79),
  ring(0.24, zFace - 0.32),
  ring(0.58, zFace - 0.16),
  ring(0.8, zFace)
];
const steel = [
  [0, '#242127'],
  [0.05, '#706975'],
  [0.1, '#e4dfe4'],
  [0.14, '#7e7782'],
  [0.27, '#554d5b'],
  [0.44, '#302b35'],
  [0.56, '#514a58'],
  [0.68, '#968896'],
  [0.78, '#5e5761'],
  [0.91, '#27232b'],
  [0.98, '#837883'],
  [1, '#454049']
];
const trim = [
  [0, '#746b77'],
  [0.12, '#fdf4f6'],
  [0.25, '#797782'],
  [0.32, '#d6d1de'],
  [0.45, '#6b6274'],
  [0.65, '#201b23'],
  [0.83, '#e6dbe2'],
  [1, '#746b78']
];
function drawBody(canvas, point, leaf, incidence, yaw) {
  const ctx = canvas.getContext('2d');
  ctx.clearRect(0, 0, 760, 640);
  const P = ([x, y, z]) => point(x, y, z),
    front = leaf && incidence > 0;
  const rims = profile.map((r) => r.map(P));
  const dark = '#110f15',
    bright = gradient(ctx, point(0, -H, -2), point(W, H, -2), trim);
  const near = front ? 0 : rims.length - 1,
    far = front ? rims.length - 1 : 0;
  paint(ctx, rims[far], dark, dark, 1.5);
  const axis = front ? -1 : 1;
  // The middle band is brushed metal. At each rounded corner the glint follows the surface normal.
  for (let k = far; k !== near; k += axis) {
    const i = min(k, k + axis),
      a = rims[k],
      b = rims[k + axis];
    for (let j = 0; j < a.length; j++) {
      const l = (j + 1) % a.length;
      const cross = (a[l][0] - a[j][0]) * (b[j][1] - a[j][1]) - (a[l][1] - a[j][1]) * (b[j][0] - a[j][0]);
      if (cross * (leaf ? -1 : 1) * axis <= 0) continue;
      const angle = profile[k][j][3];
      let color;
      if (i !== 2) color = [dark, bright, '', bright, '#3b353d', '#09080a'][i];
      else if (j % 13 === 12) color = gradient(ctx, a[j], a[l], steel);
      else {
        const light = cos(angle * 2.5 + yaw * 1.5 + 0.6);
        const g = Math.floor(58 + 32 * light + 128 * Math.pow(max(0, light), 10));
        color = `rgb(${g + 4},${g},${g + 8})`;
      }
      paint(ctx, [a[j], a[l], b[l], b[j]], color, color, 0.65);
    }
  }
  paint(ctx, rims[near], dark, bright, 1.12);
  paint(ctx, ring(1.02, front ? zBack : zFace).map(P), '#08070b', '#39363e', 0.75);
  // Narrow antenna breaks, the volume rocker and power key, and speaker slots.
  function detail(pointAt, u, v, w, h, fill, edge = 'rgba(12,8,15,.85)') {
    const arr = [];
    const R = min(w, h) * 0.47;
    for (let q = 0; q < 4; q++)
      for (let j = 0; j <= 5; j++) {
        const ang = ((q + j / 5) * Math.PI) / 2;
        arr.push(
          pointAt(
            u + Math.sign(cos(((q + 0.5) * Math.PI) / 2)) * (w / 2 - R) + R * cos(ang),
            v + Math.sign(sin(((q + 0.5) * Math.PI) / 2)) * (h / 2 - R) + R * sin(ang)
          )
        );
      }
    paint(ctx, arr, fill, edge, 0.78);
  }
  const p0 = point(W, 0, -3),
    p1 = point(W, 1, -3),
    p2 = point(W, 0, -2);
  if (((p1[0] - p0[0]) * (p2[1] - p0[1]) - (p1[1] - p0[1]) * (p2[0] - p0[0])) * (leaf ? -1 : 1) > 0) {
    const flank = (u, v) => point(W, u, v);
    for (const u of [-47, 45]) detail(flank, u, -2.62, 1.12, 3.46, '#332f38');
    if (!leaf)
      for (const [pos, len] of [
        [-31, 18],
        [-9, 12]
      ]) {
        detail(flank, pos, -2.63, len, 2.73, '#100f13');
        detail((u, v) => point(W + 0.52, u, v), pos, -2.63, len - 0.43, 2.1, bright, '#24202c');
      }
  }
  for (const dir of [1, -1]) {
    const end = (u, v) => point(u, dir * H, v);
    const a = end(1, -4),
      b = end(2, -4),
      c = end(1, -1);
    if (((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])) * dir * (leaf ? -1 : 1) > 0) continue;
    for (const x of [10, 66]) detail(end, x, -2.65, 0.85, 3.3, '#37303a');
    if (leaf) {
      for (let n = 0; n < 7; n++) detail(end, 33 + n * 1.65, -2.6, 0.85, 1.55, dark);
    } else if (dir === 1) {
      detail(end, 40, -2.67, 9, 2.4, dark, '#bcb3bc');
      detail(end, 27, -2.67, 0.9, 0.9, dark);
    } else detail(end, 22, -2.67, 0.8, 0.8, dark);
  }
}
function mapScreen(el, raw, x0, x1, z, shade, gleam) {
  const h = el.id === 'front' ? 1512 : 1440;
  const origin = raw(x0, -H + 2.54, z),
    X = raw(x1, -H + 2.54, z),
    Y = raw(x0, H - 2.54, z);
  const col = (to, n) => to.map((v, i) => (v - origin[i]) / n);
  el.style.transform = `matrix3d(${[...col(X, el.classList.contains('wide') ? 1920 : 960), ...col(Y, h), 0, 0, 1, 0, ...origin].join(',')})`;
  el.style.setProperty('--shade', shade);
  el.style.setProperty('--gleam', `${gleam}%`);
}
export function draw({ p, tiltX, fold, yaw, pitch, roll, scale, offX, offZ, bob }) {
  const cp = cos(pitch),
    sp = sin(pitch),
    cy = cos(yaw),
    sy = sin(yaw),
    cr = cos(roll),
    sr = sin(roll),
    cf = cos(fold),
    sf = sin(fold);
  const project = (leaf, x, y, z) => {
    let u = leaf ? -x * cf + z * sf : x,
      v = leaf ? x * sf + z * cf : z;
    u -= offX;
    v -= offZ;
    const a = u * cy + v * sy,
      b = -u * sy + v * cy,
      c = y * cp - b * sp,
      d = y * sp + b * cp;
    const f = 1 - d / 415;
    return [380 * f + scale * (a * cr - c * sr), bob * f + scale * (a * sr + c * cr), 0, f];
  };
  const flat =
    (raw) =>
    (...args) => {
      const [u, v, , w] = raw(...args);
      return [u / w, v / w];
    };
  const R = project.bind(null, false),
    L = project.bind(null, true),
    r = flat(R),
    l = flat(L);
  const a = l(0, 0, zFace),
    b = l(W, 0, zFace),
    d = l(0, 5, zFace);
  const facing = (b[0] - a[0]) * (d[1] - a[1]) - (b[1] - a[1]) * (d[0] - a[0]);
  drawBody(base, r, false, 1, yaw);
  // Rolled spine, visible on the stacked phone and retracted between the opened leaves.
  if (p < 0.54) {
    const ctx = base.getContext('2d'),
      radius = 4.58 * (1 - ease(p / 0.54));
    const spine = (i, y) => r(2.7 - radius * cos(i), y, radius * sin(i));
    for (let j = 0; j < 32; j++) {
      const u = -Math.PI / 2 + (j * Math.PI) / 32,
        v = u + Math.PI / 32;
      const n = Math.round(60 + 35 * sin(3 * u) + 114 * Math.pow(max(0, cos(3 * u - 0.32)), 10));
      const color = `rgb(${n + 7},${n},${n + 10})`;
      paint(ctx, [spine(u, -H + 1), spine(v, -H + 1), spine(v, H - 1), spine(u, H - 1)], color, color, 0.73);
    }
  }
  drawBody(lid, l, true, facing, yaw + fold);
  const outside = facing > 0;
  const [right, left, front] = displays;
  const wide = p === 1;
  front.hidden = !outside;
  left.hidden = outside || wide;
  right.classList.toggle('wide', wide);
  right.parentNode.classList.toggle('inside', !outside);
  const glare = 12 + 130 * p + tiltX,
    shade = 0.025 + 0.39 * (1 - p) ** 1.6;
  mapScreen(right, R, wide ? -W + 2.5 : -0.42, W - 2.5, outside ? zFace : 0, shade, glare);
  const oblique = 1 - min(1, abs(facing) / 4800);
  if (outside) mapScreen(front, L, 2.84, W - 2.56, zBack, 0.01 + 0.25 * oblique, 13 + 225 * p + tiltX * 3);
  else if (!wide) mapScreen(left, L, W - 2.5, -0.42, 0, shade, glare);
}
