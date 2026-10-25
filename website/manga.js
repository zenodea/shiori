/* Manga touches: scroll reveals, Kindle page turns and the bookmark ribbon.
   All content works without this file. */
(() => {
  'use strict';
  const motion = window.matchMedia('(prefers-reduced-motion: reduce)');

  // Reveal sections, sound effects and the cover deal as they scroll in.
  const targets = document.querySelectorAll('.reveal, .sfx, .deal');
  const show = el => {
    el.classList.add('in');
    if (el.classList.contains('deal')) setTimeout(() => el.classList.add('dealt'), 1400);
  };
  if ('IntersectionObserver' in window) {
    const io = new IntersectionObserver(entries => {
      entries.forEach(e => {
        if (!e.isIntersecting) return;
        io.unobserve(e.target);
        show(e.target);
      });
    }, { threshold: 0.2, rootMargin: '0px 0px -8% 0px' });
    targets.forEach(el => io.observe(el));
  } else {
    targets.forEach(show);
  }

  // Sections that are off screen pause their CSS animations (see .idle in styles.css).
  if ('IntersectionObserver' in window) {
    const zones = new IntersectionObserver(entries => {
      entries.forEach(e => e.target.classList.toggle('idle', !e.isIntersecting));
    }, { rootMargin: '120px 0px' });
    document.querySelectorAll('#top, .strip, #how, #eink, #parts, #themes, #queue, #download').forEach(el => zones.observe(el));
  }

  // The hero Kindle turns its pages with an e-ink flash. Click it to turn one yourself.
  const kindle = document.querySelector('#hero-kindle .kindle');
  if (kindle) {
    const pages = [...kindle.querySelectorAll('.kpage')];
    const flash = kindle.querySelector('.kflash');
    let page = 0, flipping = false;
    const flip = () => {
      if (flipping || pages.length < 2) return;
      const next = (page + 1) % pages.length;
      const swap = () => {
        pages[page].classList.remove('is-on');
        pages[next].classList.add('is-on');
        page = next;
      };
      if (motion.matches || !flash) { swap(); return; }
      flipping = true;
      flash.classList.remove('go');
      void flash.offsetWidth;
      flash.classList.add('go');
      setTimeout(swap, 110);
      setTimeout(() => { flash.classList.remove('go'); flipping = false; }, 520);
    };
    kindle.addEventListener('click', flip);
    const hero = document.getElementById('top');
    setInterval(() => { if (!document.hidden && !motion.matches && !hero?.classList.contains('idle')) flip(); }, 4200);
  }

  // The export queue fills two rows at a time while it is on screen, then starts over.
  const queue = document.querySelector('.queue');
  if (queue) {
    const rows = [...queue.querySelectorAll('.q-row')];
    const count = queue.querySelector('.q-count');
    const initial = rows.map(row => ({ state: row.dataset.state, p: parseFloat(row.style.getPropertyValue('--p')) || 0 }));
    let jobs = initial.map(job => ({ ...job, speed: 0 }));
    let visible = false, restart = 0;
    const check = '<svg width="14" height="14" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 8.5l3.2 3L13 4.5"></path></svg>Done';
    const render = () => {
      jobs.forEach((job, i) => {
        const row = rows[i];
        if (row.dataset.state !== job.state) {
          row.dataset.state = job.state;
          if (job.state === 'done') row.querySelector('.q-status').innerHTML = check;
          if (job.state === 'wait') row.querySelector('.q-status').textContent = 'Waiting';
        }
        row.style.setProperty('--p', job.p.toFixed(3));
        if (job.state === 'run') row.querySelector('.q-status').textContent = `${Math.floor(job.p * 100)}%`;
      });
      const n = state => jobs.filter(job => job.state === state).length;
      count.textContent = [n('run') && `${n('run')} running`, n('wait') && `${n('wait')} waiting`, n('done') && `${n('done')} done`].filter(Boolean).join(' · ');
    };
    const step = () => {
      if (!visible || document.hidden || motion.matches) return;
      if (restart > 0) {
        if (--restart === 0) { jobs = initial.map(job => ({ ...job, speed: 0 })); render(); }
        return;
      }
      jobs.forEach(job => {
        if (job.state !== 'run') return;
        job.speed ||= 0.018 + Math.random() * 0.016;
        job.p = Math.min(1, job.p + job.speed);
        if (job.p >= 1) {
          job.state = 'done';
          const next = jobs.find(other => other.state === 'wait');
          if (next) next.state = 'run';
        }
      });
      if (jobs.every(job => job.state === 'done')) restart = 30;
      render();
    };
    if ('IntersectionObserver' in window) {
      new IntersectionObserver(([entry]) => { visible = entry.isIntersecting; }).observe(queue);
    } else {
      visible = true;
    }
    setInterval(step, 120);
  }

  // Hero screentone: a 45° halftone whose dots grow toward the top-right corner,
  // like printed manga shading. On load it spreads out from that corner, each
  // dot growing from a point as the wave reaches it; on resize it is redrawn
  // in place.
  const tone = document.querySelector('.screentone');
  if (tone && tone.getContext) {
    let dots = [], raf = 0;
    const layout = () => {
      const ratio = Math.min(2, window.devicePixelRatio || 1);
      const w = tone.clientWidth, h = tone.clientHeight;
      if (!w || !h) return null;
      tone.width = Math.round(w * ratio); tone.height = Math.round(h * ratio);   // also clears it
      const step = 11, max = step * 0.46;
      const cx = w * 0.98, cy = h * 0.02, reach = Math.min(Math.hypot(w * 0.62, h * 0.95), w * 0.9);
      const span = Math.hypot(w, h);
      dots = [];
      for (let y = (h - span) / 2; y < (h + span) / 2; y += step) {
        for (let x = (w - span) / 2; x < (w + span) / 2; x += step) {
          // Undo the 45° rotation to find this dot's place on the page.
          const dx = x - w / 2, dy = y - h / 2;
          const px = w / 2 + (dx - dy) * Math.SQRT1_2, py = h / 2 + (dx + dy) * Math.SQRT1_2;
          const dist = Math.hypot(px - cx, py - cy) / reach;
          // Fade with distance from the corner, and over the bottom 45% of the
          // canvas so the tone never ends on a hard edge.
          const t = (1 - dist) * Math.min(1, Math.max(0, (h - py) / (h * 0.45)));
          if (t > 0.04) dots.push({ x, y, r: max * Math.pow(t, 1.3), dist, done: false });
        }
      }
      return { ratio, w, h };
    };
    // Dots are opaque and the canvas itself is 20% opaque (see styles.css), so a
    // growing dot can be painted over its smaller self. Each frame only touches
    // the dots still growing; the last frame repaints everything once, cleanly.
    const paint = (box, progress) => {
      const ctx = tone.getContext('2d');
      const final = progress >= 1;
      ctx.setTransform(box.ratio, 0, 0, box.ratio, 0, 0);
      if (final) ctx.clearRect(0, 0, box.w, box.h);
      ctx.fillStyle = 'rgb(180,67,106)';
      ctx.translate(box.w / 2, box.h / 2); ctx.rotate(Math.PI / 4); ctx.translate(-box.w / 2, -box.h / 2);
      ctx.beginPath();
      for (const dot of dots) {
        if (dot.done && !final) continue;
        // The wave front travels out from the corner; each dot eases up to full size behind it.
        const g = final ? 1 : Math.min(1, Math.max(0, (progress * 1.35 - dot.dist) / 0.35));
        if (g <= 0) continue;
        if (g >= 1) dot.done = true;
        const r = dot.r * (1 - Math.pow(1 - g, 3));
        ctx.moveTo(dot.x + r, dot.y);
        ctx.arc(dot.x, dot.y, r, 0, Math.PI * 2);
      }
      ctx.fill();
    };
    const spread = () => {
      const box = layout();
      if (!box) return;
      if (motion.matches) { paint(box, 1); return; }
      const start = performance.now() + 200, duration = 2100;
      const frame = now => {
        const p = Math.min(1, Math.max(0, (now - start) / duration));
        paint(box, p);
        if (p < 1) raf = requestAnimationFrame(frame);
      };
      raf = requestAnimationFrame(frame);
    };
    spread();
    let resizeTimer;
    window.addEventListener('resize', () => {
      clearTimeout(resizeTimer);
      resizeTimer = setTimeout(() => { cancelAnimationFrame(raf); const box = layout(); if (box) paint(box, 1); }, 150);
    });
  }

  // Animated manga cursor (mouse and trackpad only). Pressing twists the arrow
  // and squeezes it smaller; releasing springs it back and briefly pops three
  // surprise marks out from the tip. Without this, styles.css keeps the same
  // cursor as a static image.
  const fine = window.matchMedia('(hover: hover) and (pointer: fine)');
  if (fine.matches && !motion.matches) {
    const cursor = document.createElement('div');
    cursor.className = 'cursor';
    cursor.setAttribute('aria-hidden', 'true');
    cursor.innerHTML = '<svg width="32" height="32" viewBox="0 0 32 32">'
      + '<path class="cursor-marks" d="M1.5 8.5h3.2M9.5 1.2v3.2M3.2 3l2.4 2.4" fill="none" stroke-width="2.2" stroke-linecap="round"></path>'
      + '<g class="cursor-arrow"><g transform="translate(9.5 8.5) scale(.88) translate(-7 -6)">'
      + '<path d="M7 6v21l5.5-5 4 8.5 4.2-2-4-8.2 7.8-.8z" stroke="#3B2A30" stroke-width="2.4" stroke-linejoin="round"></path>'
      + '<path d="M9.6 11.5v8.5" stroke="#FFFAFB" stroke-width="1.6" stroke-linecap="round" opacity=".7"></path></g></g></svg>';
    document.body.append(cursor);
    document.documentElement.classList.add('cursor-on');
    const clickable = 'a,button,.kindle';
    window.addEventListener('pointermove', e => {
      // The tip of the arrow sits at (9.5, 8.5) inside the 32px drawing.
      cursor.style.transform = `translate3d(${e.clientX - 9.5}px,${e.clientY - 8.5}px,0)`;
      cursor.classList.add('shown');
    }, { passive: true });
    document.addEventListener('pointerover', e => {
      cursor.classList.toggle('link', !!e.target.closest?.(clickable));
    }, { passive: true });
    document.documentElement.addEventListener('pointerleave', () => cursor.classList.remove('shown'));
    window.addEventListener('pointerdown', e => {
      if (e.pointerType !== 'mouse') return;
      cursor.classList.remove('pop');
      cursor.classList.add('down');
    }, { passive: true });
    window.addEventListener('pointerup', () => {
      if (!cursor.classList.contains('down')) return;
      cursor.classList.remove('down');
      void cursor.offsetWidth;   // restart the pop animation on quick repeat clicks
      cursor.classList.add('pop');
    }, { passive: true });
    cursor.addEventListener('animationend', () => cursor.classList.remove('pop'));
  }

  // The bookmark ribbon grows with scroll progress.
  const ribbon = document.querySelector('.ribbon');
  if (ribbon) {
    let queued = false;
    const update = () => {
      queued = false;
      const max = document.documentElement.scrollHeight - innerHeight;
      ribbon.style.setProperty('--p', max > 0 ? (scrollY / max).toFixed(3) : '0');
    };
    window.addEventListener('scroll', () => {
      if (!queued) { queued = true; requestAnimationFrame(update); }
    }, { passive: true });
    window.addEventListener('resize', update);
    update();
  }
})();
