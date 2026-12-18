import type { EventSubscription } from 'expo-modules-core';

import { native } from './NativeModule';
import { validateRows } from './validate';
import {
  CONTRACT,
  CONTRACT_VERSION,
  type AppId,
  type DatasetName,
  type DatasetRows,
  type DatasetsOf,
} from './generated/contract';

export * from './generated/contract';
export { validateRows } from './validate';
export { localDate, addDays } from './dates';

/**
 * Why a read gave no rows. Every case is expected in normal use, so reads never throw:
 * - unavailable: not Android, or the native module is not in this build.
 * - not_installed: the other app is not installed, or is too old to have the provider.
 * - denied: the other app refused us (not signed with a trusted key).
 * - incompatible: the other app speaks another contract version; update one of them.
 * - unknown_dataset: the other app does not publish this dataset (yet).
 */
export type ReadFailure =
  | 'unavailable'
  | 'not_installed'
  | 'denied'
  | 'incompatible'
  | 'unknown_dataset'
  | 'unknown_app'
  | 'error';

export type ReadResult<T> =
  | { status: 'ok'; rows: T[] }
  | { status: ReadFailure; rows: []; message?: string };

export interface DateRange {
  /** Inclusive, YYYY-MM-DD. */
  from?: string;
  /** Inclusive, YYYY-MM-DD. */
  to?: string;
}

export class InvalidRowsError extends Error {
  constructor(public readonly dataset: string, public readonly problems: string[]) {
    super(`${dataset}: ${problems.slice(0, 5).join('; ')}${problems.length > 5 ? ` (+${problems.length - 5} more)` : ''}`);
    this.name = 'InvalidRowsError';
  }
}

/** True on Android builds that include the native module. */
export function isAvailable(): boolean {
  return native !== null;
}

/** Which app of the contract this is ('earnburn' or 'polloyarroz'), or null. */
export function selfAppId(): AppId | null {
  return (native?.getSelfAppId() as AppId | null) ?? null;
}

/** The app that owns a dataset. */
export function ownerOf(dataset: DatasetName): AppId {
  return CONTRACT.datasets[dataset].owner as AppId;
}

/**
 * Replaces everything this app shares for a dataset with these rows. Publish the whole window
 * the contract describes (e.g. training_days from 7 days ago to 28 ahead), not just what changed.
 * Throws InvalidRowsError when the rows break the contract; does nothing off Android.
 */
export async function publish<D extends DatasetName>(dataset: D, rows: DatasetRows[D][]): Promise<number> {
  const problems = validateRows(dataset, rows);
  if (problems.length) throw new InvalidRowsError(dataset, problems);
  if (!native) return 0;
  return native.publish(dataset, JSON.stringify(rows));
}

/** Removes everything this app shares, e.g. when the user turns sharing off. */
export async function clearPublished(): Promise<void> {
  await native?.clearPublished();
}

/** Whether the other app is installed with a provider we can see. */
export async function isAppInstalled(appId: AppId): Promise<boolean> {
  return native ? native.isAppInstalled(appId) : false;
}

/** Reads a dataset of the other app. Never throws: check `status`. */
export async function read<A extends AppId, D extends DatasetsOf<A> & DatasetName>(
  appId: A,
  dataset: D,
  range: DateRange = {},
): Promise<ReadResult<DatasetRows[D]>> {
  if (!native) return { status: 'unavailable', rows: [] };
  const res = await native.read(appId, dataset, range.from ?? null, range.to ?? null);
  if (res.status === 'ok') return { status: 'ok', rows: (res.rows ?? []) as unknown as DatasetRows[D][] };
  return { status: res.status, rows: [], message: res.message };
}

/** What the other app publishes and when it last did, to tell fresh data from stale data. */
export async function readMeta(appId: AppId) {
  if (!native) return { status: 'unavailable' as const, datasets: [] };
  const res = await native.readMeta(appId);
  return { ...res, datasets: res.datasets ?? [] };
}

/**
 * Calls `listener` whenever the other app publishes the dataset again. Returns an unsubscribe
 * function, or null when the other app is not installed (try again later, e.g. on app focus).
 */
export function watch<A extends AppId, D extends DatasetsOf<A> & DatasetName>(
  appId: A,
  dataset: D,
  listener: () => void,
): (() => void) | null {
  if (!native) return null;
  if (!native.startWatching(appId, dataset)) return null;
  const sub: EventSubscription = native.addListener('onDatasetChange', (e) => {
    if (e.appId === appId && e.dataset === dataset) listener();
  });
  return () => {
    sub.remove();
    native!.stopWatching(appId, dataset);
  };
}

export const contractVersion = CONTRACT_VERSION;
