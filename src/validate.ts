import { CONTRACT } from './generated/contract';

type ColumnDef = {
  type: string;
  nullable: boolean;
  values?: readonly string[];
  min?: number;
  max?: number;
};

const DATE = /^\d{4}-\d{2}-\d{2}$/;
const TIME = /^([01]\d|2[0-3]):[0-5]\d$/;

/**
 * Checks rows against the contract. Returns the problems found, empty when the rows are valid.
 * The native side checks the same rules (without min/max) before storing.
 */
export function validateRows(dataset: string, rows: readonly unknown[]): string[] {
  const spec = (CONTRACT.datasets as Record<string, { key: string; columns: Record<string, ColumnDef> }>)[dataset];
  if (!spec) return [`unknown dataset ${dataset}`];
  const errors: string[] = [];
  const keys = new Set<string>();
  rows.forEach((row, i) => {
    if (typeof row !== 'object' || row === null || Array.isArray(row)) {
      errors.push(`row ${i} is not an object`);
      return;
    }
    const r = row as Record<string, unknown>;
    for (const k of Object.keys(r)) {
      if (!(k in spec.columns)) errors.push(`row ${i} has unknown column ${k}`);
    }
    for (const [name, col] of Object.entries(spec.columns)) {
      const v = r[name];
      if (v === null || v === undefined) {
        if (!col.nullable) errors.push(`row ${i} misses ${name}`);
        continue;
      }
      const problem = checkValue(col, v);
      if (problem) errors.push(`row ${i} ${name}: ${problem}`);
    }
    const key = String(r[spec.key]);
    if (keys.has(key)) errors.push(`row ${i} repeats the key ${key}`);
    keys.add(key);
  });
  return errors;
}

function checkValue(col: ColumnDef, v: unknown): string | null {
  switch (col.type) {
    case 'text':
      return typeof v === 'string' ? null : 'expected text';
    case 'date':
      return typeof v === 'string' && DATE.test(v) && !Number.isNaN(Date.parse(v)) ? null : 'expected YYYY-MM-DD';
    case 'time':
      return typeof v === 'string' && TIME.test(v) ? null : 'expected HH:mm';
    case 'enum':
      return typeof v === 'string' && col.values!.includes(v) ? null : `expected one of ${col.values!.join(', ')}`;
    case 'boolean':
      return typeof v === 'boolean' ? null : 'expected boolean';
    case 'integer':
    case 'real': {
      if (typeof v !== 'number' || !Number.isFinite(v)) return 'expected a number';
      if (col.type === 'integer' && !Number.isInteger(v)) return 'expected an integer';
      if (col.min !== undefined && v < col.min) return `below ${col.min}`;
      if (col.max !== undefined && v > col.max) return `above ${col.max}`;
      return null;
    }
    default:
      return `unknown type ${col.type}`;
  }
}
