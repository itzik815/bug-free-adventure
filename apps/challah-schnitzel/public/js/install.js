import { $, html } from './common.js';

let prompt = null;
const listeners = new Set();
const installed = () => matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); prompt = e; listeners.forEach((f) => f()); });
addEventListener('appinstalled', () => { prompt = null; listeners.forEach((f) => f()); });
navigator.serviceWorker?.register('/sw.js').catch(() => {}); // needs HTTPS; the site works the same without it

/** Shows an install button where the browser allows one, or the manual steps on iPhone. */
export function install(box, label) {
  const draw = () => {
    const ios = /iP(hone|ad|od)/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
    box.hidden = installed() || (!prompt && !ios);
    if (box.hidden) return;
    box.innerHTML = prompt ? html`<button class="btn" type="button">${label}</button>` : html`<p><b>${label}</b>: בספארי לוחצים על כפתור השיתוף, ואז על "הוספה למסך הבית".</p>`;
    const b = $('button', box);
    if (b) b.onclick = async () => { const p = prompt; prompt = null; await p.prompt(); draw(); };
  };
  listeners.clear(); listeners.add(draw); draw();
}
