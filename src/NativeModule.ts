import { requireOptionalNativeModule, type EventSubscription } from 'expo-modules-core';

export type NativeStatus =
  | 'ok'
  | 'not_installed'
  | 'denied'
  | 'incompatible'
  | 'unknown_dataset'
  | 'unknown_app'
  | 'error';

export interface NativeReadResult {
  status: NativeStatus;
  providerContractVersion?: number;
  rows?: Record<string, unknown>[];
  message?: string;
}

export interface NativeMetaResult {
  status: NativeStatus;
  providerContractVersion?: number;
  datasets?: { dataset: string; contractVersion: number; updatedAt: number; rowCount: number }[];
  message?: string;
}

export interface SharedHealthContractNative {
  contractVersion: number;
  getSelfAppId(): string | null;
  publish(dataset: string, rowsJson: string): Promise<number>;
  clearPublished(): Promise<void>;
  isAppInstalled(appId: string): Promise<boolean>;
  read(appId: string, dataset: string, from: string | null, to: string | null): Promise<NativeReadResult>;
  readMeta(appId: string): Promise<NativeMetaResult>;
  startWatching(appId: string, dataset: string): boolean;
  stopWatching(appId: string, dataset: string): void;
  addListener(
    event: 'onDatasetChange',
    listener: (e: { appId: string; dataset: string }) => void,
  ): EventSubscription;
}

/** null on iOS, web and in Jest: the library then reports 'unavailable' instead of crashing. */
export const native = requireOptionalNativeModule<SharedHealthContractNative>('SharedHealthContract');
