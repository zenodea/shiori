/* Vanilla port of the approved petal motion. All content works without this file. */
(() => {
  'use strict';
  const sky = document.querySelector('.sky');
  if (!sky) return;
  const motion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const BASE_COUNT = 90;
  const MAX_BURST_PETALS = 3000;
  const WIND_STRENGTH = 1;
  const petalSvg = '<svg viewBox="0 0 20 24"><path d="M10 23C3 18 0 11 3 5c2-3.5 5-4 6-1l1 2 1-2c1-3 4-2.5 6 1 3 6 0 13-7 18z"></path></svg>';
  const rand = (a, b) => a + Math.random() * (b - a);
  let stop = null;

  function start() {
    const parts = [];
    const kindle = document.getElementById('hero-kindle');
    const originalTransform = kindle?.style.transform;
    let energy = 0, wind = 0, windTarget = 0;
    let lastY = window.scrollY, previousTime = null, raf;

    function seed(p, fromTop) {
      p.x = rand(-40, innerWidth + 40);
      p.y = fromTop ? rand(-innerHeight * 0.6, -20) : rand(-40, innerHeight);
      p.vx = rand(-0.4, 0.4); p.vy = rand(0.5, 1.4);
      p.r = rand(0, 360); p.vr = rand(-2, 2);
      p.s = rand(10, 24); p.phase = rand(0, Math.PI * 2);
      p.k = rand(0.6, 1.4); p.fall = rand(0.7, 1.5);
    }

    function create(transient = false) {
      const el = document.createElement('div');
      el.className = `petal c${parts.length % 5} d${parts.length % 3}`;
      el.innerHTML = petalSvg;
      const p = { el, transient, free: transient, o: 0 };
      seed(p, false);
      parts.push(p);
      sky.append(el);
      return p;
    }
    for (let i = 0; i < BASE_COUNT; i++) create();

    function gust(amount) {
      windTarget = Math.max(-4.5, Math.min(4.5, windTarget + amount * 0.0065 * WIND_STRENGTH));
      energy = Math.min(1, energy + Math.min(0.12, Math.abs(amount) * 0.0009 * WIND_STRENGTH));
    }

    function burst(cx, cy, count) {
      energy = Math.min(1, energy + 0.25);
      // Only OFFSCREEN, retired burst particles may be reused. Visible petals are
      // never teleported to a new click; allocate more until the safety bound.
      const free = parts.filter(p => p.transient && p.free);
      for (let i = 0; i < count; i++) {
        const p = free.pop() || (parts.length < BASE_COUNT + MAX_BURST_PETALS ? create(true) : null);
        if (!p) break;
        const angle = rand(0, Math.PI * 2), speed = rand(1.5, 5.5);
        p.x = cx; p.y = cy;
        p.vx = Math.cos(angle) * speed; p.vy = Math.sin(angle) * speed - 2.2;
        p.vr = rand(-10, 10); p.o = 1; p.free = false;
      }
    }

    const onScroll = () => {
      const dy = window.scrollY - lastY;
      lastY = window.scrollY;
      if (dy) gust(dy);
    };
    const onWheel = e => { if (window.scrollY === lastY) gust(e.deltaY); };
    const onDown = e => {
      if (!e.target.closest('a,button,input,textarea,select')) burst(e.clientX, e.clientY, 18);
    };
    const onHover = e => {
      const r = e.currentTarget.getBoundingClientRect();
      burst(r.left + r.width / 2, r.top + r.height / 2, 24);
    };
    const buttons = [...document.querySelectorAll('[data-petal-burst]')];
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('wheel', onWheel, { passive: true });
    window.addEventListener('pointerdown', onDown, { passive: true });
    buttons.forEach(el => el.addEventListener('mouseenter', onHover));

    function tick(time) {
      // Original 60Hz coefficients, normalized for high-refresh displays. Limit
      // catch-up after a stalled frame so a petal cannot jump across the screen.
      const dt = previousTime === null ? 1 : Math.min(2, (time - previousTime) / (1000 / 60));
      previousTime = time;
      const blend = rate => 1 - Math.pow(1 - rate, dt);
      const w = innerWidth, h = innerHeight;
      energy *= Math.pow(0.99, dt);
      wind += (windTarget - wind) * blend(0.08);
      windTarget *= Math.pow(0.93, dt);
      const target = window.scrollY < 30 && energy < 0.05 ? 0 : 0.18 + energy * 0.82;
      const visible = Math.ceil(BASE_COUNT * Math.min(1, 0.25 + energy));
      parts.forEach((p, i) => {
        const el = p.el;
        if (p.transient && p.free) { el.style.opacity = '0'; return; }
        p.phase += 0.03 * dt;
        const dvx = -wind * 2.2 * p.k + Math.sin(p.phase) * 0.5;
        const dvy = p.fall - wind * 1.5 * p.k;
        const ease = blend(p.transient ? 0.03 : 0.06);
        p.vx += (dvx - p.vx) * ease;
        p.vy += (dvy - p.vy) * ease;
        p.vr += (0.8 * p.k - p.vr) * blend(0.02);
        p.x += p.vx * dt; p.y += p.vy * dt; p.r += p.vr * dt;
        if (p.transient) {
          if (p.y > h + 40 || p.y < -h * 1.5 || p.x < -120 || p.x > w + 120) {
            p.free = true; el.style.opacity = '0'; return;
          }
          p.o = 1;
        } else {
          if (p.y > h + 40) seed(p, true);
          if (p.y < -h) p.y = h + 20;
          if (p.x < -60) p.x = w + 40;
          else if (p.x > w + 60) p.x = -40;
          p.o += ((i < visible ? target : 0) - p.o) * blend(0.06);
        }
        el.style.width = `${p.s}px`; el.style.height = `${p.s * 1.2}px`;
        el.style.opacity = p.o.toFixed(3);
        el.style.transform = `translate3d(${p.x.toFixed(1)}px,${p.y.toFixed(1)}px,0) rotate(${p.r.toFixed(1)}deg)`;
      });
      if (kindle) {
        const k = Math.min(1, window.scrollY / 700);
        kindle.style.transform = `rotate(${(-6 + k * 10).toFixed(2)}deg) translateY(${(-k * 30).toFixed(1)}px)`;
      }
      raf = requestAnimationFrame(tick);
    }
    raf = requestAnimationFrame(tick);
    const intro = setTimeout(() => {
      if (document.documentElement.scrollHeight <= innerHeight + 40) energy = Math.max(energy, 0.35);
    }, 1200);

    return () => {
      cancelAnimationFrame(raf);
      clearTimeout(intro);
      window.removeEventListener('scroll', onScroll);
      window.removeEventListener('wheel', onWheel);
      window.removeEventListener('pointerdown', onDown);
      buttons.forEach(el => el.removeEventListener('mouseenter', onHover));
      sky.replaceChildren();
      if (kindle) kindle.style.transform = originalTransform;
    };
  }

  function syncMotion() {
    stop?.(); stop = null;
    if (!motion.matches && !document.hidden) stop = start();
  }
  motion.addEventListener('change', syncMotion);
  document.addEventListener('visibilitychange', syncMotion);
  window.addEventListener('pagehide', () => { stop?.(); stop = null; });
  window.addEventListener('pageshow', syncMotion);
  syncMotion();
})();
