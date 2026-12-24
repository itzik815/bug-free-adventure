import { createHash, randomBytes, scryptSync, timingSafeEqual } from 'node:crypto';
import { AppError } from './catalog.js';

const DAYS = 14;
const sha = (s) => createHash('sha256').update(s).digest('hex');
const opts = { N: 2 ** 15, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };

export function hashPassword(pw) {
  if (typeof pw !== 'string' || pw.length < 10) throw new AppError(400, 'weak_password', 'הסיסמה צריכה להיות באורך 10 תווים לפחות.', { field: 'password' });
  const salt = randomBytes(16);
  return `${salt.toString('hex')}:${scryptSync(pw, salt, 32, opts).toString('hex')}`;
}
export function verifyPassword(pw, stored) {
  const [salt, hash] = stored.split(':');
  return timingSafeEqual(scryptSync(String(pw), Buffer.from(salt, 'hex'), 32, opts), Buffer.from(hash, 'hex'));
}
const DUMMY = hashPassword(randomBytes(12).toString('hex'));

export function createUser(db, username, password, role) {
  const name = String(username ?? '').trim();
  if (!/^[\p{L}\p{N}._-]{3,40}$/u.test(name)) throw new AppError(400, 'invalid', 'שם המשתמש צריך 3 תווים לפחות, בלי רווחים.', { field: 'username' });
  if (!['owner', 'staff'].includes(role)) throw new AppError(400, 'invalid', 'תפקיד לא תקין.');
  if (db.prepare('SELECT 1 FROM users WHERE username = ?').get(name)) throw new AppError(409, 'exists', 'שם המשתמש כבר תפוס.', { field: 'username' });
  return Number(db.prepare('INSERT INTO users (username, password, role, created_at) VALUES (?,?,?,?)').run(name, hashPassword(password), role, new Date().toISOString()).lastInsertRowid);
}

export function limiter(max, windowMs) {
  const hits = new Map();
  setInterval(() => { const t = Date.now(); for (const [k, v] of hits) if (v.until < t) hits.delete(k); }, windowMs).unref();
  return {
    check(k) { const h = hits.get(k); if (h && h.until > Date.now() && h.n >= max) throw new AppError(429, 'too_many', 'יותר מדי ניסיונות. אפשר לנסות שוב בעוד כמה דקות.'); },
    hit(k) { const h = hits.get(k); if (h && h.until > Date.now()) h.n++; else hits.set(k, { n: 1, until: Date.now() + windowMs }); },
    clear(k) { hits.delete(k); },
  };
}

export function login(db, username, password) {
  const u = db.prepare('SELECT * FROM users WHERE username = ? AND active = 1').get(String(username ?? '').trim());
  // Same work whether or not the user exists.
  const ok = verifyPassword(password ?? '', u?.password ?? DUMMY);
  if (!u || !ok) throw new AppError(401, 'bad_login', 'שם המשתמש או הסיסמה לא נכונים.');
  const token = randomBytes(32).toString('base64url');
  db.prepare('DELETE FROM sessions WHERE expires_at < ?').run(new Date().toISOString());
  db.prepare('INSERT INTO sessions VALUES (?,?,?)').run(sha(token), u.id, new Date(Date.now() + DAYS * 864e5).toISOString());
  return { token, user: { id: u.id, username: u.username, role: u.role } };
}

const readCookie = (req) => /(?:^|;\s*)cs_session=([\w-]+)/.exec(req.headers.cookie ?? '')?.[1];

export function sessionUser(db, req) {
  const t = readCookie(req);
  return t && db.prepare(`SELECT u.id, u.username, u.role FROM sessions s JOIN users u ON u.id = s.user_id
    WHERE s.token_hash = ? AND s.expires_at > ? AND u.active = 1`).get(sha(t), new Date().toISOString());
}
export function logout(db, req) {
  const t = readCookie(req);
  if (t) db.prepare('DELETE FROM sessions WHERE token_hash = ?').run(sha(t));
}
export const cookie = (token, secure) => `cs_session=${token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${token ? DAYS * 86400 : 0}${secure ? '; Secure' : ''}`;
