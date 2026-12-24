import { $, $$ } from './common.js';

const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v));
const ease = (t) => t * t * (3 - 2 * t);
const span = (p, a, b) => ease(clamp((p - a) / (b - a)));

/* Scroll position drives everything: open, hold, close. Transforms and opacity only. */
export function film() {
  const root = $('#film'), stage = $('.stage', root), stack = $('.stack', root);
  const layers = $$('img', stack).reverse(); // 0 = top of the challah
  const tags = $$('.tag', root), big = $('.big', root), intro = $('.intro', root), outro = $('.outro', root);
  if (matchMedia('(prefers-reduced-motion: reduce)').matches) { document.documentElement.classList.add('still'); return; }

  // Where each layer travels when open, as a share of the total spread.
  const OPEN = [-.46, -.2, .02, .23, .46], TILT = [-3.2, 1.6, -1.2, 1.4, 0];
  // Vertical centre of each layer inside the image, measured from the artwork.
  const AT = [.2, .4, .53, .64, .8];
  let H, W, size, spread, cy, target = 0, now = -1, raf = 0;

  const measure = () => {
    H = stage.offsetHeight; W = stage.offsetWidth; size = stack.offsetWidth;
    cy = stack.offsetTop + stack.offsetHeight / 2;
    spread = Math.min(H * (W < 700 ? .56 : .52), size * 1.15);
    now = -1; kick();
  };
  const progress = () => clamp(-root.getBoundingClientRect().top / (root.offsetHeight - H));

  const draw = (p) => {
    const open = span(p, .03, .46) * (1 - span(p, .72, .9));
    const lift = H * (W < 700 ? .012 : .035) * open;
    layers.forEach((el, i) => { el.style.transform = `translate3d(0, ${(OPEN[i] * spread * open + lift).toFixed(1)}px, 0) rotate(${(TILT[i] * open).toFixed(2)}deg)`; });
    stack.style.transform = `scale(${(1 - open * (W < 700 ? .14 : .2) + span(p, .72, .92) * .04).toFixed(4)})`;

    const out = span(p, .02, .16);
    big.style.opacity = 1 - out;
    big.style.transform = `translateY(${-out * H * .12}px)`;
    intro.style.opacity = 1 - span(p, .01, .08);
    intro.style.visibility = p > .08 ? 'hidden' : 'visible';

    // Phones: words sit in the gap above their layer. Wide screens: beside it.
    const h = size * 812 / 1500, phone = W < 700, k = phone ? .86 : .8, half = size * k * .43;
    [[0, .2, 1, -.19], [1, .3, -1, -.12], [4, .4, 1, -.19]].forEach(([layer, at, side, gap], i) => {
      const on = span(p, at, at + .09) * (1 - span(p, .68, .74));
      const t = tags[i], tw = t.offsetWidth, th = t.offsetHeight;
      t.style.opacity = on;
      const mid = cy + ((AT[layer] - .5) * h + OPEN[layer] * spread * open) * k + lift;
      const y = phone ? Math.max(66, mid + gap * h - th) : mid - th / 2;
      const x = phone ? (side > 0 ? W * .94 - tw : W * .06) : side > 0 ? Math.min(W - tw - 40, W / 2 + half + 40) : Math.max(40, W / 2 - half - 40 - tw);
      t.style.transform = `translate3d(${(x + side * (1 - on) * 40).toFixed(1)}px, ${y.toFixed(1)}px, 0)`;
    });

    const end = span(p, .86, .95);
    outro.style.opacity = end;
    outro.style.visibility = end > .01 ? 'visible' : 'hidden';
  };

  const tick = () => {
    raf = 0;
    now = now < 0 ? target : now + (target - now) * .18; // a little weight behind the finger
    if (Math.abs(target - now) < .0004) now = target;
    draw(now);
    if (now !== target) raf = requestAnimationFrame(tick);
  };
  const kick = () => { target = progress(); raf ||= requestAnimationFrame(tick); };
  let lastW = 0;
  const resize = () => { if (innerWidth !== lastW || matchMedia('(pointer: fine)').matches) { lastW = innerWidth; measure(); } }; // ignore the phone address bar
  addEventListener('scroll', kick, { passive: true });
  addEventListener('resize', resize);
  document.fonts?.ready.then(measure);
  lastW = innerWidth;
  measure();
}
