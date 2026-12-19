import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, renameSync, unlinkSync, writeFileSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { DatabaseSync } from 'node:sqlite';
import { join } from 'node:path';

const dir = process.argv[2];
mkdirSync(dir, { recursive: false });
const path = name => join(dir, name);
const note = name => console.log(name + ' OK');
const open = () => new DatabaseSync(path('jobs.db'));

const db = open();
console.log(db.prepare('SELECT sqlite_version() AS sqlite').get());
db.exec(`PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL;
CREATE TABLE jobs(id TEXT PRIMARY KEY, state TEXT NOT NULL
  CHECK(state IN ('queued','running','completed','failed','cancelled')));
CREATE TABLE copies(source TEXT PRIMARY KEY, approved INTEGER NOT NULL CHECK(approved=1));
INSERT INTO jobs VALUES ('a','queued'),('b','queued'),('c','queued');`);
db.exec("BEGIN; UPDATE jobs SET state='running' WHERE id='a'; ROLLBACK;");
const state = id => db.prepare('SELECT state FROM jobs WHERE id=?').get(id).state;
assert.equal(state('a'), 'queued');
note('single database rollback');
assert.throws(() => db.exec("INSERT INTO jobs VALUES ('a','queued')"), /UNIQUE/);
note('duplicate job ID rejected by SQLite');
const transition = db.prepare('UPDATE jobs SET state=? WHERE id=? AND state=?');
assert.equal(transition.run('running', 'a', 'queued').changes, 1);
assert.equal(transition.run('running', 'a', 'queued').changes, 0);
assert.equal(transition.run('completed', 'a', 'running').changes, 1);
assert.equal(transition.run('running', 'b', 'queued').changes, 1);
assert.equal(transition.run('failed', 'b', 'running').changes, 1);
assert.equal(transition.run('cancelled', 'c', 'queued').changes, 1);
assert.deepEqual(['a', 'b', 'c'].map(state), ['completed', 'failed', 'cancelled']);
note('five states and conditional transitions');
db.exec("INSERT INTO copies VALUES ('synthetic-a',1)");
assert.throws(() => db.exec("INSERT INTO copies VALUES ('synthetic-a',1)"), /UNIQUE/);
assert.throws(() => db.exec("INSERT INTO copies VALUES ('synthetic-b',0)"), /CHECK/);
note('duplicate and unapproved rows rejected');
db.close();

const child = spawnSync(process.execPath, ['-e', `
const db = new (require('node:sqlite').DatabaseSync)(process.argv[1]);
db.exec("BEGIN IMMEDIATE; INSERT INTO jobs VALUES ('crashed','running')");
require('node:fs').writeFileSync(process.argv[2], 'synthetic staged bytes');
process.exit(81);
`, path('jobs.db'), path('orphan.stage')]);
assert.equal(child.status, 81, child.stderr.toString());
const reopened = open();
assert.equal(reopened.prepare("SELECT count(*) AS total FROM jobs WHERE id='crashed'").get().total, 0);
assert.equal(reopened.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
assert(existsSync(path('orphan.stage')));
note('process exit leaves filesystem orphan after SQLite rollback');
reopened.close();
writeFileSync(path('normal.stage'), 'synthetic temporary bytes');
unlinkSync(path('normal.stage'));
assert(!existsSync(path('normal.stage')));
note('normal cleanup removes exact temporary file');
const recovery = open();
const orphanOwner = recovery.prepare("SELECT 1 FROM jobs WHERE id='crashed'").get();
recovery.close();
assert.equal(orphanOwner, undefined);
unlinkSync(path('orphan.stage'));
assert(!existsSync(path('orphan.stage')) && existsSync(path('jobs.db')));
note('reconciliation removes identified orphan and preserves database');

const original = Buffer.from('SYNTHETIC ORIGINAL\r\n');
writeFileSync(path('original.txt'), original);
const digest = data => createHash('sha256').update(data).digest('hex');
const before = digest(readFileSync(path('original.txt')));
const publicText = 'PUBLIC DOCUMENT';
const secret = 'SYNTHETIC SECRET';
const secretPixel = 'FA15CE';

function pdf(text, pixel, metadata) {
  const content = `BT /F1 24 Tf 20 120 Td (PUBLIC DOCUMENT) Tj 0 -45 Td (${text}) Tj ET\nq 40 0 0 20 20 20 cm /Im Do Q\n`;
  const image = pixel + 'FFFFFF>\n';
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Count 1 /Kids [3 0 R] >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 320 155] /Resources << /Font << /F1 4 0 R >> /XObject << /Im 6 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
    `<< /Length ${content.length} >>\nstream\n${content}endstream`,
    `<< /Type /XObject /Subtype /Image /Width 2 /Height 1 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /ASCIIHexDecode /Length ${image.length} >>\nstream\n${image}endstream`
  ];
  if (metadata) objects.push(`<< /Subject (${metadata}) >>`);
  let result = '%PDF-1.4\n';
  const offsets = [];
  for (const object of objects) {
    offsets.push(result.length);
    result += `${offsets.length} 0 obj\n${object}\nendobj\n`;
  }
  const xref = result.length;
  result += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (const offset of offsets) result += `${String(offset).padStart(10,'0')} 00000 n \n`;
  return result + `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R${metadata ? ' /Info 7 0 R' : ''} >>\nstartxref\n${xref}\n%%EOF\n`;
}
writeFileSync(path('before.pdf'), pdf(secret, secretPixel, secret));
writeFileSync(path('after.stage'), pdf('REDACTED', '000000', null));
renameSync(path('after.stage'), path('after.pdf'));
const source = readFileSync(path('before.pdf'), 'ascii');
const clean = readFileSync(path('after.pdf'), 'ascii');
for (const token of [secret, secretPixel, '/Info']) {
  assert(source.includes(token));
  assert(!clean.includes(token));
}
assert(clean.includes(publicText) && clean.includes('REDACTED') && clean.includes('000000FFFFFF>'));
assert.equal(digest(readFileSync(path('original.txt'))), before);
console.log('original TXT SHA-256:', before);
note('fresh PDF fixture removes test text, encoded pixel and metadata');
