import assert from 'node:assert/strict';
import { fork } from 'node:child_process';
import { createHash, createHmac, randomBytes } from 'node:crypto';
import { once } from 'node:events';
import { existsSync, mkdirSync, readFileSync, unlinkSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { DatabaseSync } from 'node:sqlite';

const [directory, mode] = process.argv.slice(2);
const file = name => join(directory, name);
const digest = bytes => createHash('sha256').update(bytes).digest('hex');
const log = message => console.log(message + ' OK');
const openWork = () => new DatabaseSync(file('jobs.db'));

if (mode === 'worker') {
  const db = openWork();
  db.exec("PRAGMA synchronous=FULL; BEGIN IMMEDIATE; UPDATE jobs SET state='completed' WHERE id='job-a'");
  writeFileSync(file('job-a.stage'), 'SYNTHETIC WORK IN PROGRESS');
  process.send('ready-to-kill');
  setInterval(() => {}, 1000);
} else if (mode === 'recover') {
  const db = openWork();
  assert.equal(db.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
  assert.equal(db.prepare("SELECT state FROM jobs WHERE id='job-a'").get().state, 'running');
  assert(existsSync(file('job-a.stage')));
  const failed = db.prepare("UPDATE jobs SET state='failed' WHERE id='job-a' AND state='running'");
  assert.equal(failed.run().changes, 1);
  // Exercise failed cleanup before the valid cleanup path.
  assert.throws(() => unlinkSync(file('missing-cleanup-path')));
  assert.equal(db.prepare("SELECT state FROM jobs WHERE id='job-a'").get().state, 'failed');
  assert(existsSync(file('job-a.stage')));
  assert.equal(digest(readFileSync(file('last-good.bin'))), digest(Buffer.from('SYNTHETIC LAST GOOD')));
  log('simulated cleanup failure kept job failed and previous artifact intact');
  unlinkSync(file('job-a.stage'));
  assert(!existsSync(file('job-a.stage')));
  assert.equal(db.prepare("SELECT state FROM jobs WHERE id='job-a'").get().state, 'failed');
  log('separate restarted worker detected DB/file disagreement and removed orphan after rollback');
  const retry = db.prepare("UPDATE jobs SET state='running',attempt=attempt+1 WHERE id='job-a' AND state='failed' AND ?=1 AND ?=0");
  assert.equal(retry.run(0, 0).changes, 0);
  assert.equal(retry.run(1, 1).changes, 0);
  assert.equal(retry.run(1, 0).changes, 1);
  assert.equal(retry.run(1, 0).changes, 0);
  assert.equal(db.prepare("SELECT attempt FROM jobs WHERE id='job-a'").get().attempt, 2);
  log('startup did not resume; simulated lock denies retry; one explicit unlocked retry recorded');
  db.close();
} else {
  mkdirSync(directory);
  const db = openWork();
  db.exec("PRAGMA journal_mode=WAL; CREATE TABLE jobs(id TEXT PRIMARY KEY,state TEXT,attempt INTEGER); INSERT INTO jobs VALUES ('job-a','running',1)");
  db.close();
  writeFileSync(file('last-good.bin'), 'SYNTHETIC LAST GOOD');
  const start = role => fork(fileURLToPath(import.meta.url), [directory, role]);
  const worker = start('worker');
  let deadline;
  try {
    const ready = await Promise.race([
      once(worker, 'message').then(([message]) => message),
      once(worker, 'exit').then(() => { throw new Error('Worker exited before forced termination'); }),
      new Promise((_, reject) => { deadline = setTimeout(() => reject(new Error('Worker ready timeout')), 8000); })
    ]);
    assert.equal(ready, 'ready-to-kill');
    const exit = once(worker, 'exit');
    assert(worker.kill('SIGKILL'));
    const [code, signal] = await exit;
    assert(code !== 0 || signal === 'SIGKILL');
    log('worker force-terminated mid-SQLite transaction after writing stage');
  } finally {
    clearTimeout(deadline);
    if (worker.exitCode === null && worker.signalCode === null) worker.kill('SIGKILL');
  }
  const recover = start('recover');
  const [status] = await once(recover, 'exit');
  assert.equal(status, 0);
  probePdf();
}

function probePdf() {
  const fixture = name => readFileSync(new URL('./evidence/sample-final/' + name, import.meta.url));
  const clean = fixture('after.pdf');
  const residual = fixture('before.pdf');
  const key = randomBytes(32);
  const proof = bytes => createHmac('sha256', key).update(bytes).digest('hex');
  const stage = file('candidate.pdf');
  const published = name => file(name + '.pdf');
  const db = new DatabaseSync(file('approval.db'));
  db.exec('CREATE TABLE decisions(id TEXT PRIMARY KEY,sha TEXT,hmac TEXT,state TEXT)');
  const lookup = db.prepare('SELECT * FROM decisions WHERE id=?');

  function inspect(id) {
    const bytes = readFileSync(stage);
    const state = bytes.includes('SYNTHETIC SECRET') ? 'blocked' : 'checked';
    db.prepare('INSERT INTO decisions VALUES (?,?,?,?)').run(id, digest(bytes), proof(bytes), state);
    return digest(bytes);
  }
  function approve(id, presentedDigest) {
    return db.prepare("UPDATE decisions SET state='approved' WHERE id=? AND sha=? AND state='checked'").run(id, presentedDigest).changes;
  }
  function publish(id) {
    const row = lookup.get(id);
    if (row.state !== 'approved') return false;
    const bytes = readFileSync(stage);
    if (digest(bytes) !== row.sha || proof(bytes) !== row.hmac) {
      db.prepare("UPDATE decisions SET state='invalidated' WHERE id=?").run(id);
      return false;
    }
    // Write the same verified snapshot without reopening the mutable source.
    writeFileSync(published(id), bytes, { flag: 'wx' });
    return true;
  }
  writeFileSync(stage, residual);
  assert.equal(approve('residue', inspect('residue')), 0);
  assert(!publish('residue') && !existsSync(published('residue')));
  writeFileSync(stage, clean);
  const recorded = inspect('changed');
  assert.equal(approve('changed', digest(residual)), 0);
  assert(!publish('changed'));
  assert.equal(approve('changed', recorded), 1);
  writeFileSync(stage, Buffer.concat([clean, Buffer.from('\n% SYNTHETIC POST-APPROVAL CHANGE\n')]));
  assert(!publish('changed') && !existsSync(published('changed')));
  assert.equal(lookup.get('changed').state, 'invalidated');
  writeFileSync(stage, clean);
  // Reverting the candidate does not reinstate the old approval.
  assert(!publish('changed'));
  assert.equal(approve('verified-copy', inspect('verified-copy')), 1);
  assert(publish('verified-copy'));
  const saved = readFileSync(published('verified-copy'));
  assert.deepEqual(saved, clean);
  assert.equal(digest(saved), lookup.get('verified-copy').sha);
  log('synthetic PDF residue, wrong approval target and changed bytes rejected; invalidation persisted; approved snapshot alone published');
  console.log('Verified PDF SHA-256 ' + digest(saved));
  db.close();
}
