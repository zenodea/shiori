/* Petals only live at the very bottom of the page. Reaching the footer sends a
   gust: ribbons of petals that snake from the top right to the bottom left,
   like the cherry-blossom wind in anime. It slows and passes, leaving a few
   petals drifting while you stay there. Any scroll back up blows those away
   and no new ones arrive; scrolling down to the footer again brings another
   gust. All content works without this file.

   Petals are painted on one canvas rather than as hundreds of elements, and the
   loop only runs while there are petals to move, so it stays smooth on phones. */
(() => {
  'use strict';
  const sky = document.querySelector('.sky');
  if (!sky) return;
  const motion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const BASE_COUNT = 24;
  const MAX_STORM_PETALS = 3000;
  const STORM_PETALS = 900;
  const RIBBONS = 3;
  const WIND_STRENGTH = 1;
  const PETAL = 'M10 23C3 18 0 11 3 5c2-3.5 5-4 6-1l1 2 1-2c1-3 4-2.5 6 1 3 6 0 13-7 18z';
  const COLORS = ['#F2A7BD', '#FFCAD4', '#F7B9CA', '#FADDE1', '#E98FAB'];
  const FLUTTER = [1.1, 1.6, 2.2];   // seconds per half flap
  const rand = (a, b) => a + Math.random() * (b - a);

  // Copying a small image is far cheaper than filling a shape, in Firefox
  // especially, so every colour is pre-drawn once at FLAP_STEPS flap angles:
  // tipped in 3D (rotateX 0→65°, rotateY −10→45°, eased) and seen flat-on,
  // like the CSS flutter this replaces. One row per colour.
  const FLAP_STEPS = 24, SPRITE_SCALE = 3, CELL = 100;
  function makeSprites() {
    const sheet = document.createElement('canvas');
    sheet.width = CELL * FLAP_STEPS; sheet.height = CELL * COLORS.length;
    const g = sheet.getContext('2d');
    const path = new Path2D(PETAL);
    COLORS.forEach((color, row) => {
      g.fillStyle = color;
      for (let i = 0; i < FLAP_STEPS; i++) {
        const e = i / (FLAP_STEPS - 1);
        const ax = (65 * e) * Math.PI / 180, ay = (-10 + 55 * e) * Math.PI / 180;
        const cb = Math.cos(ay) * SPRITE_SCALE, sasb = Math.sin(ax) * Math.sin(ay) * SPRITE_SCALE, ca = Math.cos(ax) * SPRITE_SCALE;
        const cx = i * CELL + CELL / 2, cy = row * CELL + CELL / 2;
        g.setTransform(cb, sasb, 0, ca, cx - cb * 10, cy - sasb * 10 - ca * 12);
        g.fill(path);
      }
    });
    return sheet;
  }
  let stop = null;

  function start() {
    const parts = [];
    const kindle = document.getElementById('hero-kindle');
    const originalTransform = kindle?.style.transform;
    let wind = 0, windTarget = 0;
    let gale = 0, galeHold = 0, stormQueue = 0, ribbons = [];
    let falling = false, armed = true, inView = false, upward = 0, scatter = false, blowT = 0;
    let lastY = window.scrollY, previousTime = null, raf = 0;
    const sprites = makeSprites();
    const canvas = document.createElement('canvas');
    canvas.style.cssText = 'position:absolute;inset:0;width:100%;height:100%';
    sky.append(canvas);
    const ctx = canvas.getContext('2d');
    let ratio = 1;
    const fit = () => {
      ratio = Math.min(2, window.devicePixelRatio || 1);
      canvas.width = Math.round(innerWidth * ratio);
      canvas.height = Math.round(innerHeight * ratio);
    };
    fit();
    window.addEventListener('resize', fit);

    function seed(p, fromTop) {
      p.x = rand(-40, innerWidth + 40);
      p.y = fromTop ? rand(-innerHeight * 0.6, -20) : rand(-40, innerHeight);
      p.vx = rand(-0.4, 0.4); p.vy = rand(0.5, 1.4);
      p.r = rand(0, 360); p.vr = rand(-2, 2);
      p.s = rand(10, 24); p.phase = rand(0, Math.PI * 2);
      p.k = rand(0.6, 1.4); p.fall = rand(0.7, 1.5);
    }

    // Base petals loop while `falling`; storm petals fly through once.
    // Either kind rests offscreen (`free`) until it is needed again.
    function create(storm = false) {
      const i = parts.length;
      // Each petal flaps on its own clock so petals revealed together don't flap in sync.
      const p = { storm, free: true, o: 0, color: i % 5, flap: FLUTTER[i % 3], flapOffset: rand(0, 2.2) };
      seed(p, true);
      parts.push(p);
      return p;
    }
    for (let i = 0; i < BASE_COUNT; i++) create();

    // Paint one petal: the sprite for its colour and flap angle, spun by `r`,
    // scaled to size and placed so the shape's centre (10, 12) sits where the
    // old CSS-transformed element put it.
    function draw(p, seconds) {
      let t = ((seconds + p.flapOffset) / p.flap) % 2;
      if (t > 1) t = 2 - t;
      const step = Math.round((0.5 - 0.5 * Math.cos(Math.PI * t)) * (FLAP_STEPS - 1));
      const th = p.r * Math.PI / 180, k = ratio * (p.s / 20) / SPRITE_SCALE;
      const ct = Math.cos(th) * k, st = Math.sin(th) * k;
      ctx.setTransform(ct, st, -st, ct, ratio * (p.x + p.s / 2), ratio * (p.y + p.s * 0.6));
      ctx.globalAlpha = p.o;
      ctx.drawImage(sprites, step * CELL, p.color * CELL, CELL, CELL, -CELL / 2, -CELL / 2, CELL, CELL);
    }

    // Start the loop if it is asleep; it goes back to sleep once nothing is on screen.
    function wake() {
      if (!raf) { previousTime = null; raf = requestAnimationFrame(tick); }
    }

    // A ribbon is a wavy wind current from past the top-right corner to past
    // the bottom-left one. Petals are only loosely pulled along it, each at its
    // own pace and with its own turbulence, so they lag, spread out and peel
    // away as the gust slows instead of tracing a shape.
    function makeRibbon(i) {
      const w = innerWidth, h = innerHeight;
      const x0 = w + 160, y0 = h * rand(-0.1, 0.35), x1 = -260, y1 = h * rand(0.65, 1.1);
      const amp = h * rand(0.08, 0.18), waves = rand(0.8, 1.4), shift = rand(0, Math.PI * 2);
      const amp2 = h * rand(0.02, 0.06), waves2 = rand(2.5, 4), shift2 = rand(0, Math.PI * 2);
      return {
        t: -0.3 * i, width: rand(80, 150),
        at(u) {
          const a = u * waves * Math.PI * 2 + shift, b = u * waves2 * Math.PI * 2 + shift2;
          const dx = x1 - x0;
          const dy = y1 - y0 + amp * waves * Math.PI * 2 * Math.cos(a) + amp2 * waves2 * Math.PI * 2 * Math.cos(b);
          const len = Math.hypot(dx, dy) || 1;
          return [x0 + dx * u, y0 + (y1 - y0) * u + amp * Math.sin(a) + amp2 * Math.sin(b), -dy / len, dx / len];
        },
      };
    }

    function stormPetal(n) {
      const p = parts.find(q => q.storm && q.free) || (parts.length < BASE_COUNT + MAX_STORM_PETALS ? create(true) : null);
      if (!p) return;
      p.ribbon = n % RIBBONS;
      p.lag = Math.pow(Math.random(), 1.4) * 0.75;
      const head = 1 - p.lag / 0.75;
      p.u = -p.lag; p.pace = rand(0.75, 1.3);
      // Most petals ride the current; some only brush it and stray wide.
      p.grip = Math.random() < 0.12 ? rand(0.08, 0.25) : rand(0.6, 1);
      p.off = rand(-1, 1) * (0.4 + 0.6 * head) * (p.grip < 0.3 ? 2 : 1);
      p.s = rand(8, 14) + head * rand(8, 22);
      p.r = rand(0, 360); p.vr = rand(-5, 5);
      p.phase = rand(0, Math.PI * 2); p.k = rand(0.6, 1.4);
      p.vx = 0; p.vy = 0; p.started = false; p.loose = false;
      // The back of every stream always lets go somewhere between the right and
      // left edges of the screen (the current is on screen for u ≈ 0.1–0.85).
      p.dropAt = p.lag > 0.32 ? 0.1 + 0.75 * Math.pow(Math.random(), 1.4) : Infinity;
      p.o = 0; p.free = false;
    }

    function gust(amount) {
      windTarget = Math.max(-4.5, Math.min(4.5, windTarget + amount * 0.0065 * WIND_STRENGTH));
    }

    function startStorm() {
      armed = false; falling = true; scatter = true;
      stormQueue = STORM_PETALS;
      ribbons = Array.from({ length: RIBBONS }, (_, i) => makeRibbon(i));
      gale = 1; galeHold = 50;
      wake();
    }

    function clear() {
      falling = false; armed = true;
      stormQueue = 0; gale = 0; galeHold = 0;
      blowT = 0;
      wake();
    }

    // Scrolled away: a gust comes in from the right and carries every petal off
    // to the left, tumbling. Petals on the right are caught first. A petal that
    // somehow lingers fades out after a couple of seconds.
    function blow(p, dt, blend, w, h) {
      const lag = Math.max(0, (w - p.x) / w) * 14;
      if (blowT > lag) {
        const ease = blend(0.07);
        p.vx += (-(20 + 16 * p.k) - p.vx) * ease;
        p.vy += ((p.k - 1) * 14 + 2 + Math.sin(p.phase) * 3 - p.vy) * ease;
        p.vr += ((p.k > 1 ? 14 : -14) - p.vr) * ease;
      }
      p.phase += 0.05 * dt;
      p.x += p.vx * dt; p.y += p.vy * dt; p.r += p.vr * dt;
      if (blowT > 130) p.o += (0 - p.o) * blend(0.1);
      if (p.x < -140 || p.y > h + 80 || p.y < -160 || p.o < 0.02) { p.free = true; return false; }
      return true;
    }

    // The hero Kindle tilts as the page scrolls; updated once per frame while scrolling.
    let tiltQueued = false;
    const tilt = () => {
      tiltQueued = false;
      if (!kindle) return;
      const k = Math.min(1, window.scrollY / 700);
      kindle.style.transform = `rotate(${(-6 + k * 10).toFixed(2)}deg) translateY(${(-k * 30).toFixed(1)}px)`;
    };
    tilt();

    const onScroll = () => {
      const dy = window.scrollY - lastY;
      lastY = window.scrollY;
      if (dy) gust(dy);
      if (!tiltQueued && window.scrollY < 1200) { tiltQueued = true; requestAnimationFrame(tilt); }
      // A small scroll up is enough to clear the petals; scrolling back down
      // while the card is still on screen brings the storm back.
      upward = dy < 0 ? upward - dy : 0;
      if (falling && upward > 24) clear();
      else if (dy > 0 && inView && armed) startStorm();
    };
    const onWheel = e => { if (window.scrollY === lastY) gust(e.deltaY); };
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('wheel', onWheel, { passive: true });

    // Petals start when the footer comes into view, or when the "Get Shiori"
    // heading reaches the middle of the screen (on phones the footer is still
    // out of sight then).
    const footer = document.querySelector('footer');
    const heading = document.querySelector('#download h2');
    let firstReport = true, nearFooter = false, headingCentred = false;
    const update = () => {
      const was = inView;
      inView = nearFooter || headingCentred;
      if (inView && !was) {
        // Opening the page already at the bottom: no storm, just the steady fall.
        if (firstReport) { falling = true; armed = false; scatter = true; wake(); }
        else if (armed) startStorm();
      } else if (!inView && was && falling) {
        clear();
      }
      firstReport = false;
    };
    const watch = (el, margin, set) => {
      if (!el || !('IntersectionObserver' in window)) return null;
      const o = new IntersectionObserver(([entry]) => { set(entry.isIntersecting); update(); }, { rootMargin: margin });
      o.observe(el);
      return o;
    };
    const observers = [
      watch(footer, '0px 0px 40px 0px', v => { nearFooter = v; }),
      watch(heading, '-35% 0px -35% 0px', v => { headingCentred = v; }),
    ];

    function tick(time) {
      // Original 60Hz coefficients, normalized for high-refresh displays. Limit
      // catch-up after a stalled frame so a petal cannot jump across the screen.
      const dt = previousTime === null ? 1 : Math.min(2, (time - previousTime) / (1000 / 60));
      previousTime = time;
      const blend = rate => 1 - Math.pow(1 - rate, dt);
      const w = innerWidth, h = innerHeight;
      wind += (windTarget - wind) * blend(0.08);
      windTarget *= Math.pow(0.93, dt);
      if (galeHold > 0) galeHold -= dt; else gale *= Math.pow(0.985, dt);
      if (!falling) blowT += dt;
      for (let n = Math.min(stormQueue, Math.ceil(60 * dt)); n > 0; n--, stormQueue--) stormPetal(stormQueue);
      // The gust moves fast at first, then slows as it passes.
      const ribbonSpeed = (0.005 + 0.011 * gale) * dt;
      const seconds = time / 1000;
      let active = 0;
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      parts.forEach(p => {
        if (p.free) {
          // Resting base petals rejoin while the fall is on: spread over the whole
          // screen when it starts, from above the screen after that.
          if (p.storm || !falling) return;
          seed(p, !scatter);
          p.free = false; p.o = 0;
        }
        if (!falling) {
          if (p.storm && p.u < 0) { p.free = true; return; }
          if (blow(p, dt, blend, w, h)) { active++; draw(p, seconds); }
          return;
        }
        if (p.storm) {
          const r = ribbons[p.ribbon];
          if (!r) { p.free = true; return; }
          if (!p.loose) p.u += ribbonSpeed * p.pace * (1 + 0.25 * Math.sin(p.phase * 0.7));
          p.phase += 0.05 * dt;
          const [x, y, nx, ny] = r.at(Math.min(p.u, 1.3));
          const spread = p.off * r.width * (1 + 0.35 * Math.sin(p.phase * 0.5));
          const tx = x + nx * spread, ty = y + ny * spread;
          if (p.u < 0) { active++; return; }
          if (!p.started) { p.started = true; p.x = tx; p.y = ty; }
          if (!p.loose && (gale < 0.22 || p.u >= p.dropAt)) p.loose = true;
          if (p.loose) {
            // The gust has passed: the tail lets go of the current, slows and
            // settles into a gentle, swaying fall.
            const ease = blend(0.04);
            p.vx += (-0.15 * p.k + Math.sin(p.phase) * 0.6 - p.vx) * ease;
            p.vy += (0.6 + 0.5 * p.k - p.vy) * ease;
            p.vr += (0.8 * p.k - p.vr) * blend(0.02);
          } else {
            // Loose pull toward the current, weakening as the gust dies down,
            // plus each petal's own flutter and a little gravity.
            const pull = 0.035 * p.grip * (0.4 + 0.6 * gale);
            p.vx += ((tx - p.x) * pull + Math.sin(p.phase * 1.3 + p.y * 0.01) * 0.22 * p.k) * dt;
            p.vy += ((ty - p.y) * pull + Math.cos(p.phase * 1.1 + p.x * 0.012) * 0.22 * p.k + 0.03) * dt;
            const damp = Math.pow(0.9, dt);
            p.vx *= damp; p.vy *= damp;
          }
          p.x += p.vx * dt; p.y += p.vy * dt;
          p.r += (p.vr + p.vx * 0.6) * dt;
          if (p.u > 0.3 && (p.x < -120 || p.y > h + 60 || p.x > w + 220 || p.y < -h)) { p.free = true; return; }
          if (p.u > 1.6 && !p.loose) { p.free = true; return; }
          // Fade in as it enters.
          p.o += (Math.min(1, p.u * 10) - p.o) * blend(0.3);
          active++;
          draw(p, seconds);
          return;
        }
        p.phase += 0.03 * dt;
        // The few petals left behind drift slowly down and to the left.
        const push = gale * 6 + 0.8;
        const dvx = -wind * 2.2 * p.k - push * p.k + Math.sin(p.phase) * 0.5;
        const dvy = p.fall * 0.5 - wind * 1.5 * p.k + push * 0.8 * p.k;
        const ease = blend(0.06);
        p.vx += (dvx - p.vx) * ease;
        p.vy += (dvy - p.vy) * ease;
        p.vr += (0.8 * p.k - p.vr) * blend(0.02);
        p.x += p.vx * dt; p.y += p.vy * dt; p.r += p.vr * dt;
        if (p.y > h + 40) seed(p, true);
        if (p.x < -60) p.x = w + 40;
        else if (p.x > w + 60) p.x = -40;
        p.o += (0.85 - p.o) * blend(0.06);
        active++;
        draw(p, seconds);
      });
      scatter = false;
      // Sleep when nothing is left to move; startStorm, clear and the footer wake it.
      raf = active || falling || stormQueue ? requestAnimationFrame(tick) : 0;
    }

    return () => {
      cancelAnimationFrame(raf);
      observers.forEach(o => o?.disconnect());
      window.removeEventListener('resize', fit);
      window.removeEventListener('scroll', onScroll);
      window.removeEventListener('wheel', onWheel);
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
