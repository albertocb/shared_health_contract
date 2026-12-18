const contract = require('../contract/contract.json');

/**
 * Expo config plugin. In app.json:
 *
 *   "plugins": [["shared-health-contract", { "trustedCertsSha256": [] }]]
 *
 * Adds to the app's AndroidManifest:
 *  - the read-only <provider> at <package>.sharedhealth, exported, guarded in code by
 *    the caller's package name and signing certificate (see docs/content-provider.md);
 *  - <queries> for the other apps of the contract, so Android 11+ lets us see them;
 *  - the extra trusted certificates, if any (e.g. a second debug key).
 *
 * Options:
 *  - trustedCertsSha256: extra SHA-256 digests of signing certificates to trust, on top of
 *    the ones in contract/contract.json and the app's own.
 */

const PROVIDER_CLASS = 'expo.modules.sharedhealthcontract.SharedHealthProvider';
const META_TRUSTED_CERTS = 'expo.modules.sharedhealthcontract.TRUSTED_CERTS';

function selfApp(packageName) {
  const entry = Object.entries(contract.apps).find(([, app]) => app.package === packageName);
  if (!entry) {
    throw new Error(
      `shared-health-contract: android.package "${packageName}" is not one of the apps in contract/contract.json ` +
        `(${Object.values(contract.apps).map((a) => a.package).join(', ')}).`,
    );
  }
  return { id: entry[0], ...entry[1] };
}

function normalizeDigest(d) {
  const clean = String(d).trim().replace(/:/g, '').toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(clean)) throw new Error(`shared-health-contract: "${d}" is not a SHA-256 digest.`);
  return clean;
}

function applyToManifest(manifest, packageName, options = {}) {
  const self = selfApp(packageName);
  const authority = `${packageName}${contract.authoritySuffix}`;
  const application = manifest.manifest.application && manifest.manifest.application[0];
  if (!application) throw new Error('shared-health-contract: AndroidManifest has no <application>.');

  // <provider>: replace ours if present, so running prebuild twice gives the same result.
  application.provider = (application.provider || []).filter((p) => p.$['android:name'] !== PROVIDER_CLASS);
  application.provider.push({
    $: {
      'android:name': PROVIDER_CLASS,
      'android:authorities': authority,
      'android:exported': 'true',
      // Never let another app write: the provider also refuses writes in code.
      'android:grantUriPermissions': 'false',
    },
  });

  // Extra trusted certificates.
  const extra = (options.trustedCertsSha256 || []).map(normalizeDigest);
  application['meta-data'] = (application['meta-data'] || []).filter((m) => m.$['android:name'] !== META_TRUSTED_CERTS);
  if (extra.length) {
    application['meta-data'].push({ $: { 'android:name': META_TRUSTED_CERTS, 'android:value': extra.join(',') } });
  }

  // <queries> for the other apps: package visibility and their providers.
  const others = Object.entries(contract.apps).filter(([id]) => id !== self.id).map(([, app]) => app);
  const root = manifest.manifest;
  root.queries = root.queries || [];
  const already = (q) =>
    (q.package || []).some((p) => others.some((o) => p.$['android:name'] === o.package)) ||
    (q.provider || []).some((p) => others.some((o) => p.$['android:authorities'] === `${o.package}${contract.authoritySuffix}`));
  root.queries = root.queries.filter((q) => !already(q));
  root.queries.push({
    package: others.map((o) => ({ $: { 'android:name': o.package } })),
    provider: others.map((o) => ({ $: { 'android:authorities': `${o.package}${contract.authoritySuffix}` } })),
  });

  return manifest;
}

const withSharedHealthContract = (config, options = {}) => {
  const packageName = config.android && config.android.package;
  if (!packageName) throw new Error('shared-health-contract: set android.package in app.json.');
  // Required here, not at the top, so the manifest logic can be tested without Expo installed.
  const { withAndroidManifest } = require('expo/config-plugins');
  return withAndroidManifest(config, (cfg) => {
    cfg.modResults = applyToManifest(cfg.modResults, packageName, options);
    return cfg;
  });
};

module.exports = withSharedHealthContract;
module.exports.applyToManifest = applyToManifest;
