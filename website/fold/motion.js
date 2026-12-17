const stage = document.querySelector('.fold-stage');
const world = stage.querySelector('.world');
const reduced = matchMedia('(prefers-reduced-motion: reduce)');
const clamp = (n, lo = 0, hi = 1) => Math.max(lo, Math.min(hi, n));
const ease = t => t * t * (3 - 2 * t);
const mix = (a, b, t) => a + (b - a) * t;
const rad = Math.PI / 180;

// Print the screentone and speed lines once, then move them with the phone.
function ink() {
  const ctx = world.querySelector('#dots').getContext('2d');
  ctx.scale(2, 2);
  ctx.translate(400, 360);
  ctx.rotate(-.32);
  ctx.fillStyle = 'rgba(180,67,106,.56)';
  for (let y = -380; y < 380; y += 7) {
    for (let x = -380; x < 380; x += 7) {
      const radius = clamp((314 - Math.hypot(x * .94, y)) / 92) * 1.38 * (1 - .38 * Math.cos(.014 * x + .016 * y));
      if (radius < .21) continue;
      ctx.beginPath();
      ctx.arc(x, y, radius, 0, Math.PI * 2);
      ctx.fill();
    }
  }
  let seed = 8789, lines = '';
  const random = () => (seed = seed * 16807 % 2147483647) / 2147483647;
  for (const [start, count] of [[-179, 8], [-152, 5], [-128, 6], [-58, 4], [-29, 7], [-4, 6], [20, 6], [47, 5], [121, 6], [151, 5], [170, 5]]) {
    let angle = start;
    for (let i = 0; i < count; i++) {
      angle += .48 + random() * 1.7;
      const x = 185 + random() * 69, end = 288 + random() * 92, h = .45 + random() ** 3 * 2;
      lines += `<path transform="rotate(${angle})" d="M${x} 0 L${end} ${-h * .55}l${-random() * 36} ${h}Z"/>`;
    }
  }
  world.querySelector('.lines').innerHTML = `<g transform="translate(380 302) scale(1.055 .85)">${lines}</g>`;
}

let draw, progress = 0, tiltX = 0, tiltY = 0, targetX = 0, targetY = 0;
let sequence = [], frame = 0, previous = 0, visible = false, drag = null;

// Both renderers follow the same camera, from closed (0) to perfectly flat (1).
function pose() {
  const p = progress, arch = Math.sin(p * Math.PI);
  world.style.setProperty('--openness', p);
  world.style.setProperty('--arch', arch);
  world.style.setProperty('--pop', ease(clamp((p - .84) / .14)));
  world.style.setProperty('--tilt', tiltX);
  draw({
    p, tiltX, fold: (1 - p) * Math.PI,
    yaw: (mix(28, -19, ease(p)) - 18 * arch + tiltX) * rad,
    pitch: (mix(10, 13, p) + 6 * arch + tiltY) * rad,
    roll: (mix(9, -4.2, ease(p)) - 3 * arch) * rad,
    scale: mix(4.15, 3.69, p) - .51 * arch * arch,
    offX: 40.35 * (1 - ease(clamp((p - .30) / .60))), offZ: 29 * arch, bob: 307 + arch * 7
  });
  const open = p >= .5;
  if (stage.getAttribute('aria-pressed') !== String(open)) {
    stage.setAttribute('aria-pressed', String(open));
  }
}

function wake() {
  if (!frame && visible && !document.hidden) frame = requestAnimationFrame(step);
}
function step(now) {
  frame = 0;
  const elapsed = previous ? Math.min(50, now - previous) : 16;
  previous = now;
  const item = sequence[0], last = progress;
  if (item) {
    item.from ??= progress;
    item.time += elapsed;
    const t = clamp(item.time / item.duration);
    if (item.end !== undefined) progress = mix(item.from, item.end, ease(t));
    if (t === 1) sequence.shift();
  }
  const tilting = Math.abs(targetX - tiltX) + Math.abs(targetY - tiltY) > .04;
  if (tilting) {
    const follow = 1 - Math.exp(-elapsed / 90);
    tiltX += follow * (targetX - tiltX);
    tiltY += follow * (targetY - tiltY);
  }
  if (tilting || progress !== last) pose();
  if (sequence.length || tilting) wake();
  else previous = 0;
}
const move = (duration, end) => ({ time: 0, duration, end });
function settle(end) {
  if (reduced.matches) {
    progress = end;
    pose();
  } else {
    sequence = [move(350 + 650 * Math.abs(progress - end), end)];
    wake();
  }
}
function motionPreference() {
  if (reduced.matches) {
    sequence = [];
    targetX = targetY = tiltX = tiltY = 0;
    progress = 1;
  }
  pose();
}
function visibility() {
  previous = 0;
  cancelAnimationFrame(frame);
  frame = 0;
  wake();
}

function controls() {
  stage.addEventListener('pointerdown', e => {
    if (!e.isPrimary || e.button !== 0) return;
    drag = { x: e.clientX, start: progress, id: e.pointerId };
    stage.setPointerCapture(e.pointerId);
    sequence = [];
  });
  stage.addEventListener('pointermove', e => {
    const rect = stage.getBoundingClientRect();
    if (drag && drag.id === e.pointerId) {
      const dx = e.clientX - drag.x;
      if (Math.abs(dx) <= 4 && !drag.direction) return;
      drag.direction ??= (drag.start < .5 ? -1 : 1) * Math.sign(dx);
      progress = clamp(drag.start - dx * drag.direction / (rect.width * .48));
      if (!reduced.matches) pose();
    } else if (e.pointerType === 'mouse' && !reduced.matches) {
      targetX = clamp((e.clientX - rect.left) / rect.width - .5, -.5, .5) * 13;
      targetY = clamp(.5 - (e.clientY - rect.top) / rect.height, -.5, .5) * 10;
      wake();
    }
  });
  stage.addEventListener('pointerleave', () => { targetX = targetY = 0; wake(); });
  stage.addEventListener('pointerup', e => {
    if (drag?.id !== e.pointerId) return;
    settle(Number(drag.direction ? progress > .5 : progress < .5));
    drag = null;
  });
  stage.addEventListener('pointercancel', e => {
    if (drag?.id !== e.pointerId) return;
    settle(Number(drag.start >= .5));
    drag = null;
  });
  // Mouse and touch finish on pointerup; keyboard and assistive clicks have no pointer.
  stage.addEventListener('click', e => { if (!e.detail) settle(Number(progress < .5)); });
}

async function renderer() {
  const canvas = stage.querySelector('#fold8');
  const gl = canvas.getContext('webgl2', { alpha: true, antialias: true, powerPreference: 'low-power' });
  if (gl) {
    try {
      const { createRenderer } = await import('./webgl.js');
      const render = await createRenderer(stage, gl);
      canvas.parentNode.classList.add('real');
      canvas.addEventListener('webglcontextlost', async () => {
        draw = (await import('./fallback.js')).draw;
        canvas.parentNode.classList.remove('real');
        pose();
      }, { once: true });
      return render;
    } catch (err) {
      console.warn('Using the canvas phone instead:', err);
    }
  }
  return (await import('./fallback.js')).draw;
}

async function init() {
  const images = [...stage.querySelectorAll('.glass img')].map(img => {
    img.loading = 'eager';
    return img.decode();
  });
  [draw] = await Promise.all([renderer(), ...images]);
  ink();
  stage.disabled = false;
  stage.setAttribute('aria-label', 'Unfold Shiori Home');
  controls();
  sequence = [move(2250), move(2050, 1)];
  motionPreference();
  reduced.addEventListener('change', motionPreference);
  document.addEventListener('visibilitychange', visibility);
  new ResizeObserver(([entry]) => {
    world.style.setProperty('--zoom', entry.contentRect.width / 760);
    pose();
  }).observe(stage);
  new IntersectionObserver(([entry]) => {
    visible = entry.intersectionRatio >= .35;
    visibility();
  }, { threshold: .35 }).observe(stage);
}

// Don't fetch the 3D engine or the model for visitors who only see the desktop section.
if ('IntersectionObserver' in window && 'ResizeObserver' in window) {
  new IntersectionObserver(([entry], observer) => {
    if (!entry.isIntersecting) return;
    observer.disconnect();
    init().catch(err => console.warn('Keeping the static phone preview:', err));
  }, { rootMargin: '700px 0px' }).observe(stage);
}
