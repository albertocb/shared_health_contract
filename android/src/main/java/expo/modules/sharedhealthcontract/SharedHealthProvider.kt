package expo.modules.sharedhealthcontract

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import expo.modules.sharedhealthcontract.generated.ColumnType
import expo.modules.sharedhealthcontract.generated.Contract
import org.json.JSONObject

/**
 * The read-only "window" each app opens for the other one.
 *
 *   content://<package>.sharedhealth/meta                 what this app publishes, and when
 *   content://<package>.sharedhealth/<dataset>?from=&to=  rows of a dataset, dates inclusive
 *
 * It is exported (other apps can reach it) but every call checks who is calling: see
 * CallerVerifier. Writes are refused: each app only writes its own data.
 */
class SharedHealthProvider : ContentProvider() {
  private lateinit var verifier: CallerVerifier
  private val matcher = UriMatcher(UriMatcher.NO_MATCH)

  override fun onCreate(): Boolean {
    val ctx = context ?: return false
    verifier = CallerVerifier(ctx)
    val authority = ctx.packageName + Contract.AUTHORITY_SUFFIX
    matcher.addURI(authority, META, CODE_META)
    matcher.addURI(authority, "*", CODE_DATASET)
    // Keep onCreate cheap: it runs on the main thread when the app process starts.
    return true
  }

  override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
    val ctx = context!!
    if (!verifier.isAllowed(Binder.getCallingUid())) {
      throw SecurityException("Caller is not an app of the shared health contract, or is not signed with a trusted key")
    }
    val store = SnapshotStore.get(ctx)
    // Read our own files with our own identity, not the caller's.
    val token = Binder.clearCallingIdentity()
    try {
      val cursor = when (matcher.match(uri)) {
        CODE_META -> metaCursor(store)
        CODE_DATASET -> datasetCursor(store, uri, projection)
        else -> throw IllegalArgumentException("Unknown uri $uri")
      }
      cursor.setNotificationUri(ctx.contentResolver, uri)
      cursor.extras = Bundle().apply { putInt(EXTRA_CONTRACT_VERSION, Contract.VERSION) }
      return cursor
    } finally {
      Binder.restoreCallingIdentity(token)
    }
  }

  private fun metaCursor(store: SnapshotStore): MatrixCursor {
    val cursor = MatrixCursor(META_COLUMNS)
    store.meta().forEach { cursor.addRow(arrayOf<Any?>(it.dataset, it.contractVersion, it.updatedAt, it.rowCount, Contract.VERSION)) }
    return cursor
  }

  private fun datasetCursor(store: SnapshotStore, uri: Uri, projection: Array<out String>?): MatrixCursor {
    val name = uri.lastPathSegment
    val spec = Contract.DATASETS[name] ?: throw IllegalArgumentException("Unknown dataset $name")
    val wanted = projection?.toList() ?: spec.columns.map { it.name }
    val columns = wanted.map { col -> spec.columns.firstOrNull { it.name == col } ?: throw IllegalArgumentException("Unknown column $col in $name") }
    val cursor = MatrixCursor(columns.map { it.name }.toTypedArray())
    for (row in store.rows(spec, uri.getQueryParameter("from"), uri.getQueryParameter("to"))) {
      cursor.addRow(columns.map { col -> toCursorValue(row, col.name, col.type) })
    }
    return cursor
  }

  private fun toCursorValue(row: JSONObject, name: String, type: ColumnType): Any? {
    if (!row.has(name) || row.isNull(name)) return null
    return when (type) {
      ColumnType.BOOLEAN -> if (row.getBoolean(name)) 1L else 0L
      ColumnType.INTEGER -> row.getLong(name)
      ColumnType.REAL -> row.getDouble(name)
      else -> row.getString(name)
    }
  }

  override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
    CODE_META -> "vnd.android.cursor.dir/vnd.sharedhealth.meta"
    CODE_DATASET -> "vnd.android.cursor.dir/vnd.sharedhealth.${uri.lastPathSegment}"
    else -> null
  }

  override fun insert(uri: Uri, values: ContentValues?): Uri? = readOnly()
  override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = readOnly()
  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = readOnly()

  private fun readOnly(): Nothing = throw UnsupportedOperationException("The shared health provider is read-only")

  companion object {
    const val META = "meta"
    const val EXTRA_CONTRACT_VERSION = "contract_version"
    val META_COLUMNS = arrayOf("dataset", "contract_version", "updated_at", "row_count", "provider_contract_version")
    private const val CODE_META = 1
    private const val CODE_DATASET = 2
  }
}
