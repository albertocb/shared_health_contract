package expo.modules.sharedhealthcontract

import android.content.Context
import android.os.Process
import java.util.concurrent.ConcurrentHashMap

/**
 * Decides whether the app behind a Binder call may read the provider.
 *
 * A caller is let in when it is one of the apps the contract names AND it is signed with a
 * trusted certificate (see Config.trustedCerts). The package name alone is not enough:
 * anyone can install an app called com.albertocb.polloyarroz; nobody else has the key.
 */
internal class CallerVerifier(private val context: Context) {
  private val decisions = ConcurrentHashMap<Int, Boolean>()

  fun isAllowed(uid: Int): Boolean {
    if (uid == Process.myUid()) return true
    return decisions.getOrPut(uid) { decide(uid) }
  }

  /** Forget cached decisions, e.g. after an app was reinstalled under another uid. */
  fun clear() = decisions.clear()

  private fun decide(uid: Int): Boolean {
    val packages = context.packageManager.getPackagesForUid(uid) ?: return false
    val trusted = Config.trustedCerts(context)
    return packages.any { pkg ->
      Config.appByPackage(pkg) != null && Signatures.of(context, pkg).any { it in trusted }
    }
  }
}
