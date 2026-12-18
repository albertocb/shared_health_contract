package expo.modules.sharedhealthcontract

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.security.MessageDigest

/** SHA-256 digests of the certificates an installed package is signed with. */
internal object Signatures {
  @SuppressLint("PackageManagerGetSignatures")
  @Suppress("DEPRECATION")
  fun of(context: Context, packageName: String): List<String> {
    val pm = context.packageManager
    return try {
      val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
          ?: return emptyList()
        // With key rotation, the history lists the current certificate and the past ones.
        if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
      } else {
        pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures ?: return emptyList()
      }
      signatures.map { sha256(it.toByteArray()) }
    } catch (e: PackageManager.NameNotFoundException) {
      emptyList()
    }
  }

  fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
