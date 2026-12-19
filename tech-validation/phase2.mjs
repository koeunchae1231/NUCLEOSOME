import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createCipheriv, createDecipheriv, createHash, createHmac, randomBytes, timingSafeEqual } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, unlinkSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { DatabaseSync } from 'node:sqlite';

const script = fileURLToPath(import.meta.url);
const [dir, scenario] = process.argv.slice(2);
const file = name => join(dir, name);
const database = name => new DatabaseSync(file(name));
const log = message => console.log(message + ' OK');
const sha = bytes => createHash('sha256').update(bytes).digest('hex');
const mac = (key, bytes) => createHmac('sha256', key).update(bytes).digest('hex');

if (scenario === 'crash-key') {
  const db = database('keys.db');
  db.exec('PRAGMA synchronous=FULL; BEGIN IMMEDIATE');
  db.prepare('UPDATE vault SET generation=3, envelope=?').run('uncommitted synthetic replacement');
  process.exit(81);
}
if (scenario === 'crash-file') {
  const db = database('work.db');
  db.exec("BEGIN IMMEDIATE; INSERT INTO work VALUES ('crashed','running',1)");
  writeFileSync(file('crashed.stage'), 'synthetic staging data');
  process.exit(82);
}
function fault(name, code) {
  const result = spawnSync(process.execPath, ['--disable-warning=ExperimentalWarning', script, dir, name]);
  assert.equal(result.status, code, result.stderr.toString());
}

mkdirSync(dir);
const openssl = 'C:/Program Files/Git/usr/bin/openssl.exe';
function derive(syntheticPassword, salt) {
  const result = spawnSync(openssl, ['kdf', '-binary', '-keylen', '32',
    '-kdfopt', 'pass:' + syntheticPassword, '-kdfopt', 'hexsalt:' + salt.toString('hex'),
    '-kdfopt', 'memcost:65536', '-kdfopt', 'lanes:1', '-kdfopt', 'iter:3', 'ARGON2ID']);
  assert.equal(result.status, 0, result.stderr.toString());
  assert.equal(result.stdout.length, 32);
  return result.stdout;
}
function seal(key, purpose, data) {
  const nonce = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', key, nonce);
  cipher.setAAD(Buffer.from(purpose));
  const encrypted = Buffer.concat([cipher.update(data), cipher.final()]);
  return Buffer.concat([nonce, cipher.getAuthTag(), encrypted]).toString('base64');
}
function open(key, purpose, envelope) {
  const bytes = Buffer.from(envelope, 'base64');
  const cipher = createDecipheriv('aes-256-gcm', key, bytes.subarray(0, 12));
  cipher.setAAD(Buffer.from(purpose));
  cipher.setAuthTag(bytes.subarray(12, 28));
  return Buffer.concat([cipher.update(bytes.subarray(28)), cipher.final()]);
}
function cryptoProbe() {
  const original = randomBytes(32);
  const backup = randomBytes(32);
  const recovery = randomBytes(32);
  const replacement = randomBytes(32);
  const oldPassword = derive('synthetic-old-password', randomBytes(16));
  const salt = randomBytes(16);
  const newPassword = derive('synthetic-new-password', salt);
  assert(!timingSafeEqual(original, backup));
  let db = database('keys.db');
  db.exec('PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL; CREATE TABLE vault(generation INT, envelope TEXT, recovery TEXT, salt TEXT)');
  const oldRecovery = seal(recovery, 'recover-original', original);
  db.prepare('INSERT INTO vault VALUES (1,?,?,?)')
    .run(seal(oldPassword, 'password-original', original), oldRecovery, 'synthetic-unused');
  const oldBackup = seal(backup, 'backup-data', Buffer.from('SYNTHETIC BACKUP'));
  const backupHash = sha(Buffer.from(oldBackup));
  const recoveryBackup = seal(recovery, 'recover-backup', backup);
  const recoveryRoot = open(recovery, 'recover-original', oldRecovery);
  const recoverByPassword = open(oldPassword, 'password-original', db.prepare('SELECT envelope FROM vault').get().envelope);
  assert.deepEqual(recoverByPassword, recoveryRoot);
  const oldBackupProtection = seal(recoverByPassword, 'password-backup', backup);
  writeFileSync(file('historical-backup.json'), JSON.stringify({ oldBackup, oldBackupProtection, recoveryBackup }));
  db.exec('BEGIN IMMEDIATE');
  db.prepare('UPDATE vault SET generation=2, envelope=?, recovery=?, salt=?')
    .run(seal(newPassword, 'password-original', recoveryRoot), seal(replacement, 'recover-original', recoveryRoot), salt.toString('hex'));
  db.exec('COMMIT');
  db.close();
  fault('crash-key', 81);
  db = database('keys.db');
  const row = db.prepare('SELECT * FROM vault').get();
  const storedBackup = JSON.parse(readFileSync(file('historical-backup.json'), 'utf8'));
  assert.equal(row.generation, 2);
  const newRoot = open(derive('synthetic-new-password', Buffer.from(row.salt, 'hex')), 'password-original', row.envelope);
  assert.deepEqual(newRoot, original);
  assert.equal(open(open(newRoot, 'password-backup', storedBackup.oldBackupProtection), 'backup-data', storedBackup.oldBackup).toString(), 'SYNTHETIC BACKUP');
  assert.equal(open(open(recovery, 'recover-backup', storedBackup.recoveryBackup), 'backup-data', storedBackup.oldBackup).toString(), 'SYNTHETIC BACKUP');
  assert.equal(sha(Buffer.from(storedBackup.oldBackup)), backupHash);
  log('Argon2id password change and unchanged old backup restore');
  assert.throws(() => open(recovery, 'recover-original', row.recovery));
  assert.deepEqual(open(replacement, 'recover-original', row.recovery), original);
  assert.deepEqual(open(recovery, 'recover-original', oldRecovery), original);
  log('rotated recovery credential rejected for live envelope but retained historical envelope still opens');
  log('reopened SQLite retained committed generation and authenticated envelope after exit 81 mid-update');
  assert.equal(db.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
  db.close();
}

function workProbe() {
  let db = database('work.db');
  db.exec("PRAGMA journal_mode=WAL; CREATE TABLE work(id TEXT PRIMARY KEY,state TEXT,attempt INTEGER); INSERT INTO work VALUES ('retry','failed',1)");
  db.close();
  fault('crash-file', 82);
  db = database('work.db');
  assert.equal(db.prepare("SELECT state FROM work WHERE id='crashed'").get(), undefined);
  assert(existsSync(file('crashed.stage')));
  unlinkSync(file('crashed.stage'));
  assert(!existsSync(file('crashed.stage')));
  log('rollback left stage file; orphan identified and removed independently');
  const retry = db.prepare("UPDATE work SET state='running',attempt=attempt+1 WHERE id='retry' AND state='failed' AND ?=1 AND ?=1 AND ?=0 AND ?=1");
  for (const values of [[0,1,0,1],[1,0,0,1],[1,1,1,1],[1,1,0,0]]) {
    assert.equal(retry.run(...values).changes, 0);
  }
  assert.equal(db.prepare("SELECT attempt FROM work WHERE id='retry'").get().attempt, 1);
  assert.equal(retry.run(1,1,0,1).changes, 1);
  assert.equal(retry.run(1,1,0,1).changes, 0);
  log('explicit retry requires permission, unlocked state, valid integrity and failed-stage match');
  db.close();
}

function statusProbe() {
  const original = database('original-status.db');
  const pdf = database('pdf-status.db');
  original.exec("CREATE TABLE jobs(id TEXT PRIMARY KEY, state TEXT); INSERT INTO jobs VALUES ('cross-db','running')");
  pdf.exec("CREATE TABLE results(id TEXT PRIMARY KEY, state TEXT); INSERT INTO results VALUES ('cross-db','pending')");
  const sourceStatus = () => original.prepare("SELECT state FROM jobs WHERE id='cross-db'").get().state;
  const pdfStatus = () => pdf.prepare("SELECT state FROM results WHERE id='cross-db'").get().state;
  const complete = (originalState, pdfState) => original.prepare(
    "UPDATE jobs SET state='completed' WHERE id='cross-db' AND state='running' AND ?='running' AND ?='verified'"
  ).run(originalState, pdfState).changes;
  // This harness passes status snapshots directly. It does not model authorization or an IPC race.
  assert.equal(complete(sourceStatus(), pdfStatus()), 0);
  assert.equal(sourceStatus(), 'running');
  pdf.exec("UPDATE results SET state='verified' WHERE id='cross-db'");
  assert.equal(complete(sourceStatus(), pdfStatus()), 1);
  assert.equal(sourceStatus(), 'completed');
  log('separate SQLite databases: pending peer result blocks completion; verified result permits it');
  original.close();
  pdf.close();
}

function pdfProbe() {
  const fixture = name => readFileSync(new URL('./evidence/sample-final/' + name, import.meta.url));
  const before = fixture('before.pdf');
  const after = fixture('after.pdf');
  const changed = Buffer.concat([after, Buffer.from('% synthetic post-scan edit\n')]);
  const key = randomBytes(32);
  const record = bytes => ({ digest: sha(bytes), proof: mac(key, bytes) });
  const gate = (bytes, scan, approval) => {
    if (scan.digest !== sha(bytes) || scan.proof !== mac(key, bytes)) return 'rescan';
    if (scan.findsResidue || scan.highRisk) return 'deny';
    if (!scan.complete || scan.uncertain) return 'review';
    if (approval !== scan.digest) return 'no-approval';
    return scan.lowRisk ? 'approved-with-warning' : 'approved';
  };
  const clean = { ...record(after), complete: true };
  const residue = { ...record(before), complete: true, findsResidue: before.includes('SYNTHETIC SECRET') };
  assert.equal(gate(before, residue, residue.digest), 'deny');
  assert.equal(gate(after, clean, undefined), 'no-approval');
  assert.equal(gate(after, clean, clean.digest), 'approved');
  assert.equal(gate(changed, clean, clean.digest), 'rescan');
  assert.equal(gate(after, { ...clean, proof: 'invalid' }, clean.digest), 'rescan');
  assert.equal(gate(after, { ...clean, uncertain: true }, clean.digest), 'review');
  assert.equal(gate(after, { ...clean, complete: false }, clean.digest), 'review');
  assert.equal(gate(after, { ...clean, highRisk: true }, clean.digest), 'deny');
  assert.equal(gate(after, { ...clean, lowRisk: true }, clean.digest), 'approved-with-warning');
  log('final PDF byte change and wrong HMAC rejected; residue denied; uncertain or incomplete held; approval required');
}
cryptoProbe();
workProbe();
statusProbe();
pdfProbe();
