package expo.modules.sharedhealthcontract

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import expo.modules.sharedhealthcontract.generated.AppSpec
import expo.modules.sharedhealthcontract.generated.Contract

/** Where this app stands in the contract, read once from the contract and the manifest. */
internal object Config {
  /** Manifest meta-data (written by the config plugin): extra trusted SHA-256 digests, comma separated. */
  const val META_TRUSTED_CERTS = "expo.modules.sharedhealthcontract.TRUSTED_CERTS"

  fun authorityOf(app: AppSpec): String = app.packageName + Contract.AUTHORITY_SUFFIX

  fun appById(id: String): AppSpec? = Contract.APPS.firstOrNull { it.id == id }

  fun appByPackage(packageName: String): AppSpec? = Contract.APPS.firstOrNull { it.packageName == packageName }

  /** This app in the contract, or null when the library runs in an app the contract does not know. */
  fun self(context: Context): AppSpec? = appByPackage(context.packageName)

  @Volatile private var trustedCache: Set<String>? = null

  /**
   * Digests a caller may be signed with: those in the contract, the one this app is signed
   * with (so two debug builds, both signed with the debug key, also talk), and any extra
   * digest given to the config plugin.
   */
  fun trustedCerts(context: Context): Set<String> {
    trustedCache?.let { return it }
    val set = HashSet<String>()
    Contract.APPS.forEach { set.add(normalize(it.signingCertSha256)) }
    Signatures.of(context, context.packageName).forEach { set.add(it) }
    val extra = try {
      val info = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
      info.metaData?.getString(META_TRUSTED_CERTS)
    } catch (e: PackageManager.NameNotFoundException) {
      null
    }
    extra?.split(',')?.map { normalize(it) }?.filter { it.isNotEmpty() }?.forEach { set.add(it) }
    return set.also { trustedCache = it }
  }

  fun normalize(digest: String): String = digest.trim().replace(":", "").lowercase()

  val isAtLeastP: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
}
