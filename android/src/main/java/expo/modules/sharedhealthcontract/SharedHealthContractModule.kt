package expo.modules.sharedhealthcontract

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import expo.modules.kotlin.exception.CodedException
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.sharedhealthcontract.generated.ColumnType
import expo.modules.sharedhealthcontract.generated.Contract
import expo.modules.sharedhealthcontract.generated.DatasetSpec
import org.json.JSONArray

class NotInContractException(pkg: String) :
  CodedException("ERR_NOT_IN_CONTRACT", "The package $pkg is not an app of the shared health contract", null)

class NotOwnerException(dataset: String, owner: String) :
  CodedException("ERR_NOT_OWNER", "Only $owner publishes $dataset", null)

class UnknownDatasetException(dataset: String) :
  CodedException("ERR_UNKNOWN_DATASET", "Unknown dataset $dataset", null)

class InvalidRowsException(message: String) :
  CodedException("ERR_INVALID_ROWS", message, null)

/**
 * The JavaScript side of the library: publishes this app's datasets into its provider,
 * and reads the other app's provider.
 */
class SharedHealthContractModule : Module() {
  private val context: Context
    get() = appContext.reactContext ?: throw IllegalStateException("React context is not available")

  private val observers = HashMap<String, ContentObserver>()
  private var observerThread: HandlerThread? = null

  override fun definition() = ModuleDefinition {
    Name("SharedHealthContract")

    Events(CHANGE_EVENT)

    Constant("contractVersion") { Contract.VERSION }

    Function("getSelfAppId") { Config.self(context)?.id }

    /** Replaces the whole dataset with these rows (a JSON array) and tells readers it changed. */
    AsyncFunction("publish") { dataset: String, rowsJson: String ->
      val self = Config.self(context) ?: throw NotInContractException(context.packageName)
      val spec = Contract.DATASETS[dataset] ?: throw UnknownDatasetException(dataset)
      if (spec.owner != self.id) throw NotOwnerException(dataset, spec.owner)
      val rows = try {
        JSONArray(rowsJson).also { RowValidator.validate(spec, it) }
      } catch (e: Exception) {
        throw InvalidRowsException(e.message ?: "Invalid rows")
      }
      SnapshotStore.get(context).replace(spec, rows)
      val base = Uri.parse("content://${Config.authorityOf(self)}")
      context.contentResolver.notifyChange(base.buildUpon().appendPath(dataset).build(), null)
      context.contentResolver.notifyChange(base.buildUpon().appendPath(SharedHealthProvider.META).build(), null)
      rows.length()
    }

    /** Deletes everything this app published (e.g. when the user turns sharing off). */
    AsyncFunction("clearPublished") {
      SnapshotStore.get(context).clear()
      Config.self(context)?.let { self ->
        (Contract.DATASETS.keys + SharedHealthProvider.META).forEach { path ->
          context.contentResolver.notifyChange(Uri.parse("content://${Config.authorityOf(self)}/$path"), null)
        }
      }
    }

    AsyncFunction("isAppInstalled") { appId: String ->
      val app = Config.appById(appId) ?: return@AsyncFunction false
      context.packageManager.resolveContentProvider(Config.authorityOf(app), 0) != null
    }

    /** Reads a dataset of another app. Never throws for the expected failures: see ReadResult in src/. */
    AsyncFunction("read") { appId: String, dataset: String, from: String?, to: String? ->
      read(appId, dataset, from, to)
    }

    AsyncFunction("readMeta") { appId: String -> readMeta(appId) }

    /** Returns false when the other app is not installed (Android refuses to watch a missing provider). */
    Function("startWatching") { appId: String, dataset: String -> startWatching(appId, dataset) }

    Function("stopWatching") { appId: String, dataset: String -> stopWatching(appId, dataset) }

    OnDestroy {
      observers.keys.toList().forEach { key -> key.split('/').let { stopWatching(it[0], it[1]) } }
      observerThread?.quitSafely()
    }
  }

  private fun uriOf(appId: String, path: String): Uri? {
    val app = Config.appById(appId) ?: return null
    return Uri.parse("content://${Config.authorityOf(app)}/$path")
  }

  private fun read(appId: String, dataset: String, from: String?, to: String?): Map<String, Any?> {
    val spec = Contract.DATASETS[dataset] ?: return status("unknown_dataset")
    if (spec.owner != appId) return status("unknown_dataset")
    val base = uriOf(appId, dataset) ?: return status("unknown_app")
    val uri = base.buildUpon().apply {
      from?.let { appendQueryParameter("from", it) }
      to?.let { appendQueryParameter("to", it) }
    }.build()
    return guarded {
      context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val version = c.extras?.getInt(SharedHealthProvider.EXTRA_CONTRACT_VERSION, 0) ?: 0
        if (version != Contract.VERSION) return@use status("incompatible", "providerContractVersion" to version)
        mapOf("status" to "ok", "providerContractVersion" to version, "rows" to cursorRows(c, spec))
      } ?: status("not_installed")
    }
  }

  private fun readMeta(appId: String): Map<String, Any?> {
    val uri = uriOf(appId, SharedHealthProvider.META) ?: return status("unknown_app")
    return guarded {
      context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val version = c.extras?.getInt(SharedHealthProvider.EXTRA_CONTRACT_VERSION, 0) ?: 0
        val datasets = ArrayList<Map<String, Any?>>()
        while (c.moveToNext()) {
          datasets.add(mapOf(
            "dataset" to c.getString(c.getColumnIndexOrThrow("dataset")),
            "contractVersion" to c.getInt(c.getColumnIndexOrThrow("contract_version")),
            "updatedAt" to c.getLong(c.getColumnIndexOrThrow("updated_at")).toDouble(),
            "rowCount" to c.getInt(c.getColumnIndexOrThrow("row_count")),
          ))
        }
        mapOf("status" to "ok", "providerContractVersion" to version, "datasets" to datasets)
      } ?: status("not_installed")
    }
  }

  /** A column this build knows but the other app's older build does not send comes back as null. */
  private fun cursorRows(c: Cursor, spec: DatasetSpec): List<Map<String, Any?>> {
    val indexes = spec.columns.map { it to c.getColumnIndex(it.name) }
    val rows = ArrayList<Map<String, Any?>>(c.count)
    while (c.moveToNext()) {
      rows.add(indexes.associate { (col, i) ->
        col.name to if (i < 0 || c.isNull(i)) null else when (col.type) {
          ColumnType.BOOLEAN -> c.getLong(i) != 0L
          ColumnType.INTEGER -> c.getLong(i).toDouble()
          ColumnType.REAL -> c.getDouble(i)
          else -> c.getString(i)
        }
      })
    }
    return rows
  }

  private inline fun guarded(block: () -> Map<String, Any?>): Map<String, Any?> = try {
    block()
  } catch (e: SecurityException) {
    status("denied", "message" to e.message)
  } catch (e: IllegalArgumentException) {
    // An older provider that does not know this dataset yet.
    status("unknown_dataset", "message" to e.message)
  } catch (e: Exception) {
    status("error", "message" to e.message)
  }

  private fun status(s: String, vararg extra: Pair<String, Any?>): Map<String, Any?> = mapOf("status" to s, *extra)

  @Synchronized
  private fun startWatching(appId: String, dataset: String): Boolean {
    val key = "$appId/$dataset"
    if (observers.containsKey(key)) return true
    val uri = uriOf(appId, dataset) ?: return false
    val thread = observerThread ?: HandlerThread("SharedHealthObserver").also { it.start(); observerThread = it }
    val observer = object : ContentObserver(Handler(thread.looper)) {
      override fun onChange(selfChange: Boolean) {
        sendEvent(CHANGE_EVENT, mapOf("appId" to appId, "dataset" to dataset))
      }
    }
    return try {
      context.contentResolver.registerContentObserver(uri, false, observer)
      observers[key] = observer
      true
    } catch (e: SecurityException) {
      false
    }
  }

  @Synchronized
  private fun stopWatching(appId: String, dataset: String) {
    observers.remove("$appId/$dataset")?.let { context.contentResolver.unregisterContentObserver(it) }
  }

  companion object {
    const val CHANGE_EVENT = "onDatasetChange"
  }
}
