// Starts the game. If part of it did not arrive from the host phone, tries again by itself.
(() => {
  const say = t => { document.getElementById('homeNote').textContent = t; };
  let tries = 0;
  try { tries = +sessionStorage.ziraTries || 0; } catch { /* private mode */ }
  const remember = n => { try { sessionStorage.ziraTries = n; return true; } catch { return false; } };
  document.body.classList.add(window.ZiraApp ? 'app' : 'web');
  document.getElementById('who').addEventListener('submit', e => e.preventDefault()); // a tap before we are ready must not reload the page
  import('./app.js').then(() => remember(0), e => {
    console.error(e);
    if (e instanceof SyntaxError) return say('הדפדפן ישן מדי למשחק. עדכנו אותו ונסו שוב.');
    if (tries < 5 && remember(tries + 1)) { say('החיבור לטלפון המארח נקטע. מנסים שוב.'); setTimeout(() => location.reload(), 1200); } else { remember(0); say('המשחק לא נטען: ' + e.message + '. ודאו ששני הטלפונים על אותה רשת וטענו את הדף מחדש.'); }
  });
})();
