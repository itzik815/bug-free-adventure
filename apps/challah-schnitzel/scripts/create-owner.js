import { mkdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { createInterface } from 'node:readline/promises';
import { openDb } from '../server/db.js';
import { createUser } from '../server/auth.js';

const dir = resolve(process.env.DATA_DIR || 'data');
mkdirSync(dir, { recursive: true });
const rl = createInterface({ input: process.stdin, output: process.stdout });
const username = await rl.question('Username: ');
const password = await rl.question('Password (10+ characters, visible while typing): ');
rl.close();
try { createUser(openDb(join(dir, 'shop.db')), username, password, 'owner'); console.log('Owner created.'); }
catch (e) { console.error(e.message); process.exitCode = 1; }
