import { test } from 'node:test';
import assert from 'node:assert/strict';
import { validateRows } from '../src/validate.ts';
import { localDate, addDays } from '../src/dates.ts';

const day = {
  date: '2026-12-18',
  is_training_day: true,
  planned_start_time: '12:30',
  session_name: 'Torso A',
  block_focus: 'hypertrophy',
  is_deload: false,
  block_week: 3,
  season_week: 7,
  status: 'planned',
  estimated_duration_min: 70,
  estimated_kcal: null,
};

test('accepts valid rows', () => {
  assert.deepEqual(validateRows('training_days', [day]), []);
  assert.deepEqual(validateRows('nutrition_goal', [{ id: 'current', phase: 'cut', rate_pct_per_week: -0.5, since_date: null }]), []);
});

test('reports each kind of problem', () => {
  const problems = validateRows('training_days', [
    { ...day, date: '2026-12-01', planned_start_time: '25:00' },
    { ...day, date: '18/12/2026' },
    { ...day, date: '2026-12-03', block_focus: 'cardio' },
    { ...day, date: '2026-12-04', status: undefined },
    { ...day, date: '2026-12-05', block_week: 1.5 },
    { ...day, date: '2026-12-06', extra: 1 },
  ]);
  assert.equal(problems.length, 6, problems.join('\n'));
});

test('rejects repeated keys and out-of-range numbers', () => {
  assert.match(validateRows('training_days', [day, day]).join(), /repeats the key/);
  assert.match(
    validateRows('discomfort', [{ id: 'a', date: '2026-12-18', region: 'elbow', side: null, score: 11, intensity: null, trend: null }]).join(),
    /above 10/,
  );
});

test('rejects an unknown dataset', () => {
  assert.deepEqual(validateRows('nope', []), ['unknown dataset nope']);
});

test('local dates', () => {
  const d = new Date(2026, 11, 31, 23, 30);
  assert.equal(localDate(d), '2026-12-31');
  assert.equal(addDays(1, d), '2027-01-01');
  assert.equal(addDays(-31, d), '2026-11-30');
});
