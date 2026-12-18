package expo.modules.sharedhealthcontract

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import expo.modules.sharedhealthcontract.generated.ColumnType
import expo.modules.sharedhealthcontract.generated.Contract
import expo.modules.sharedhealthcontract.generated.DatasetSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * The library's own small SQLite database, separate from the app's. The app's JavaScript
 * publishes a snapshot of each dataset here; the provider serves it from here, so it can
 * answer while the app is closed and without touching the app's schema.
 */
internal class SnapshotStore private constructor(context: Context) :
  SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """CREATE TABLE rows (
           dataset TEXT NOT NULL,
           row_key TEXT NOT NULL,
           row_date TEXT,
           data TEXT NOT NULL,
           PRIMARY KEY (dataset, row_key))"""
    )
    db.execSQL("CREATE INDEX rows_by_date ON rows (dataset, row_date)")
    db.execSQL(
      """CREATE TABLE datasets (
           name TEXT PRIMARY KEY,
           contract_version INTEGER NOT NULL,
           updated_at INTEGER NOT NULL,
           row_count INTEGER NOT NULL)"""
    )
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    // Snapshots are a copy of data that lives in the app: dropping them is safe,
    // the app publishes them again on its next start.
    db.execSQL("DROP TABLE IF EXISTS rows")
    db.execSQL("DROP TABLE IF EXISTS datasets")
    onCreate(db)
  }

  /** Replaces every row of the dataset with these, in one transaction. */
  fun replace(spec: DatasetSpec, rows: JSONArray, now: Long = System.currentTimeMillis()) {
    val db = writableDatabase
    db.beginTransaction()
    try {
      db.delete("rows", "dataset = ?", arrayOf(spec.name))
      for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        db.insertOrThrow("rows", null, ContentValues().apply {
          put("dataset", spec.name)
          put("row_key", row.get(spec.key).toString())
          put("row_date", spec.dateColumn?.let { row.optString(it, null) })
          put("data", row.toString())
        })
      }
      db.insertWithOnConflict("datasets", null, ContentValues().apply {
        put("name", spec.name)
        put("contract_version", Contract.VERSION)
        put("updated_at", now)
        put("row_count", rows.length())
      }, SQLiteDatabase.CONFLICT_REPLACE)
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  /** Rows of a dataset, oldest date first. from/to are inclusive YYYY-MM-DD bounds. */
  fun rows(spec: DatasetSpec, from: String?, to: String?): List<JSONObject> {
    val where = StringBuilder("dataset = ?")
    val args = arrayListOf(spec.name)
    if (spec.dateColumn != null) {
      if (from != null) { where.append(" AND row_date >= ?"); args.add(from) }
      if (to != null) { where.append(" AND row_date <= ?"); args.add(to) }
    }
    readableDatabase.query("rows", arrayOf("data"), where.toString(), args.toTypedArray(), null, null, "row_date, row_key")
      .use { c ->
        val out = ArrayList<JSONObject>(c.count)
        while (c.moveToNext()) out.add(JSONObject(c.getString(0)))
        return out
      }
  }

  data class Meta(val dataset: String, val contractVersion: Int, val updatedAt: Long, val rowCount: Int)

  fun meta(): List<Meta> =
    readableDatabase.query("datasets", arrayOf("name", "contract_version", "updated_at", "row_count"), null, null, null, null, "name")
      .use { c ->
        val out = ArrayList<Meta>()
        while (c.moveToNext()) out.add(Meta(c.getString(0), c.getInt(1), c.getLong(2), c.getInt(3)))
        out
      }

  fun clear() {
    writableDatabase.apply { delete("rows", null, null); delete("datasets", null, null) }
  }

  companion object {
    private const val DB_NAME = "shared_health_contract.db"
    private const val DB_VERSION = 1

    @Volatile private var instance: SnapshotStore? = null

    fun get(context: Context): SnapshotStore =
      instance ?: synchronized(this) { instance ?: SnapshotStore(context).also { instance = it } }
  }
}

/** Checks rows against the contract before they are stored. Throws IllegalArgumentException. */
internal object RowValidator {
  private val DATE = Regex("""^\d{4}-\d{2}-\d{2}$""")
  private val TIME = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")

  fun validate(spec: DatasetSpec, rows: JSONArray) {
    val keys = HashSet<String>()
    for (i in 0 until rows.length()) {
      val row = rows.optJSONObject(i) ?: fail(spec, i, "is not an object")
      val unknown = row.keys().asSequence().filter { k -> spec.columns.none { it.name == k } }.toList()
      if (unknown.isNotEmpty()) fail(spec, i, "has unknown columns $unknown")
      for (col in spec.columns) {
        val v = if (row.has(col.name)) row.get(col.name) else JSONObject.NULL
        if (v == JSONObject.NULL) {
          if (!col.nullable) fail(spec, i, "misses ${col.name}")
          continue
        }
        val ok = when (col.type) {
          ColumnType.TEXT -> v is String
          ColumnType.DATE -> v is String && DATE.matches(v)
          ColumnType.TIME -> v is String && TIME.matches(v)
          ColumnType.ENUM -> v is String && v in col.values
          ColumnType.BOOLEAN -> v is Boolean
          ColumnType.INTEGER -> v is Number && v.toDouble() == Math.floor(v.toDouble())
          ColumnType.REAL -> v is Number
        }
        if (!ok) fail(spec, i, "has an invalid ${col.name}: $v")
      }
      val key = row.get(spec.key).toString()
      if (!keys.add(key)) fail(spec, i, "repeats the key $key")
    }
  }

  private fun fail(spec: DatasetSpec, index: Int, what: String): Nothing =
    throw IllegalArgumentException("${spec.name}: row $index $what")
}
