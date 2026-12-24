import { mkdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { backup, openDb } from './db.js';
import { createApp } from './app.js';
import { createUser } from './auth.js';

const env = process.env;
const dataDir = resolve(env.DATA_DIR || 'data');
mkdirSync(dataDir, { recursive: true });
const db = openDb(join(dataDir, 'shop.db'));

if (!db.prepare('SELECT 1 FROM users').get()) {
  if (env.OWNER_USERNAME && env.OWNER_PASSWORD) {
    createUser(db, env.OWNER_USERNAME, env.OWNER_PASSWORD, 'owner');
    console.log('Owner account created. Remove OWNER_PASSWORD from the environment.');
  } else console.log('No owner account yet. Run: npm run create-owner');
}

const production = env.NODE_ENV === 'production';
const app = createApp({ db, dataDir, secureCookies: production, trustProxy: env.TRUST_PROXY === '1' });
const port = Number(env.PORT) || 3000;
const server = app.listen(port, () => console.log(`http://localhost:${port}`));

const runBackup = () => { try { backup(db, join(dataDir, 'backups')); } catch (e) { console.error('Backup failed', e); } };
setInterval(runBackup, 24 * 3600e3).unref();
if (production) runBackup();

for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => server.close(() => { db.close(); process.exit(0); }));
