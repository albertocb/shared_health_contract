import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const contract = JSON.parse(readFileSync(new URL('../contract/contract.json', import.meta.url)));
const TYPES = new Set(['text', 'date', 'time', 'enum', 'boolean', 'integer', 'real']);

test('every dataset is well formed', () => {
  for (const [name, ds] of Object.entries(contract.datasets)) {
    assert.match(name, /^[a-z][a-z0-9_]*$/, `${name}: snake_case name`);
    assert.ok(contract.apps[ds.owner], `${name}: owner ${ds.owner} is an app`);
    assert.ok(ds.columns[ds.key], `${name}: key ${ds.key} is a column`);
    assert.equal(ds.columns[ds.key].nullable, false, `${name}: key is not nullable`);
    if (ds.dateColumn) assert.equal(ds.columns[ds.dateColumn]?.type, 'date', `${name}: dateColumn is a date`);
    assert.ok(Number.isInteger(ds.since) && ds.since <= contract.contractVersion, `${name}: since`);
    for (const [col, def] of Object.entries(ds.columns)) {
      assert.match(col, /^[a-z][a-z0-9_]*$/, `${name}.${col}: snake_case`);
      assert.ok(TYPES.has(def.type), `${name}.${col}: type ${def.type}`);
      assert.equal(typeof def.nullable, 'boolean', `${name}.${col}: nullable`);
      if (def.type === 'enum') assert.ok(def.values?.length, `${name}.${col}: enum values`);
    }
  }
});

test('apps have distinct packages and SHA-256 digests', () => {
  const apps = Object.values(contract.apps);
  assert.equal(new Set(apps.map((a) => a.package)).size, apps.length);
  for (const a of apps) assert.match(a.signingCertSha256, /^[0-9a-f]{64}$/);
});
