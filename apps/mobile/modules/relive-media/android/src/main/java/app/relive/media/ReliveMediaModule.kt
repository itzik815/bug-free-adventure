package app.relive.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.io.File
import java.io.FileOutputStream

/**
 * Read-only access to the device's videos through MediaStore.
 *
 * This module never writes to, moves, or deletes the user's original files.
 * All functions are AsyncFunctions and run off the main thread.
 */
class ReliveMediaModule : Module() {
  private val context: Context
    get() = appContext.reactContext ?: throw Exceptions.ReactContextLost()

  private val collection: Uri
    get() = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

  override fun definition() = ModuleDefinition {
    Name("ReliveMedia")

    /** "full" | "partial" | "none" — what the app can currently see. */
    Function("getAccessLevel") {
      accessLevel()
    }

    Function("hasLocationAccess") {
      granted(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }

    /** Identifies the MediaStore database instance and its change counter. */
    Function("getStoreState") {
      val generation: Long? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL)
        } else null
      mapOf(
        "version" to MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL),
        "generation" to generation,
        "sdk" to Build.VERSION.SDK_INT
      )
    }

    /** Video albums ("buckets") with their video counts. */
    AsyncFunction("listAlbums") {
      val counts = LinkedHashMap<String, Pair<String, Int>>()
      query(
        arrayOf(MediaStore.Video.Media.BUCKET_ID, MediaStore.Video.Media.BUCKET_DISPLAY_NAME),
        null, null, "${MediaStore.Video.Media.BUCKET_DISPLAY_NAME} ASC"
      )?.use { c ->
        val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_ID)
        val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        while (c.moveToNext()) {
          val id = c.getString(idCol) ?: continue
          val name = c.getString(nameCol) ?: ""
          val prev = counts[id]
          counts[id] = name to ((prev?.second ?: 0) + 1)
        }
      }
      counts.map { (id, v) -> mapOf("id" to id, "name" to v.first, "count" to v.second) }
    }

    /** Every visible video id with its last-modified generation (cheap; used to detect deletions). */
    AsyncFunction("listIds") {
      val ids = ArrayList<String>()
      query(arrayOf(MediaStore.Video.Media._ID), null, null, null)?.use { c ->
        val col = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
        while (c.moveToNext()) ids.add(c.getLong(col).toString())
      }
      ids
    }

    /**
     * Full metadata for videos. With [sinceGeneration] (Android 11+) only rows changed after
     * that generation are returned, which makes repeat scans fast.
     */
    AsyncFunction("scanVideos") { sinceGeneration: Double? ->
      val selection: String?
      val args: Array<String>?
      if (sinceGeneration != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        selection = "${MediaStore.MediaColumns.GENERATION_MODIFIED} > ?"
        args = arrayOf(sinceGeneration.toLong().toString())
      } else {
        selection = null
        args = null
      }
      val out = ArrayList<Map<String, Any?>>()
      query(VIDEO_COLUMNS, selection, args, "${MediaStore.Video.Media.DATE_TAKEN} DESC")?.use { c ->
        while (c.moveToNext()) out.add(readRow(c))
      }
      out
    }

    /**
     * Reads the GPS location stored inside each video file. Requires ACCESS_MEDIA_LOCATION;
     * returns an empty map otherwise. Opens each file, so call it in small batches.
     */
    AsyncFunction("readLocations") { ids: List<String> ->
      val result = HashMap<String, Map<String, Double>>()
      if (!granted(Manifest.permission.ACCESS_MEDIA_LOCATION)) return@AsyncFunction result
      for (id in ids) {
        val uri = MediaStore.setRequireOriginal(ContentUris.withAppendedId(collection, id.toLong()))
        val retriever = MediaMetadataRetriever()
        try {
          retriever.setDataSource(context, uri)
          parseIso6709(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
            ?.let { result[id] = mapOf("lat" to it.first, "lng" to it.second) }
        } catch (_: Exception) {
          // Unreadable or removed file: skip it.
        } finally {
          try { retriever.release() } catch (_: Exception) {}
        }
      }
      result
    }

    /** Cached JPEG thumbnail for a video; returns a file:// uri or null. */
    AsyncFunction("getThumbnail") { id: String, size: Int ->
      val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
      val file = File(dir, "${id}_$size.jpg")
      if (file.exists() && file.length() > 0) return@AsyncFunction Uri.fromFile(file).toString()
      try {
        val uri = ContentUris.withAppendedId(collection, id.toLong())
        val bmp: Bitmap = context.contentResolver.loadThumbnail(uri, Size(size, size), null)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        bmp.recycle()
        Uri.fromFile(file).toString()
      } catch (_: Exception) {
        null
      }
    }
  }

  private fun granted(permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

  private fun accessLevel(): String = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && granted(Manifest.permission.READ_MEDIA_VIDEO) -> "full"
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> "full"
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
      granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> "partial"
    else -> "none"
  }

  private fun query(projection: Array<String>, selection: String?, args: Array<String>?, sort: String?): Cursor? {
    if (accessLevel() == "none") return null
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val bundle = Bundle().apply {
        selection?.let { putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, it) }
        args?.let { putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, it) }
        sort?.let { putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, it) }
        // Skip pending (still being written) and trashed items.
        putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
      }
      context.contentResolver.query(collection, projection, bundle, null)
    } else {
      context.contentResolver.query(collection, projection, selection, args, sort)
    }
  }

  private fun readRow(c: Cursor): Map<String, Any?> {
    fun long(name: String): Long? = c.getColumnIndex(name).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) }
    fun str(name: String): String? = c.getColumnIndex(name).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getString(it) }
    val id = long(MediaStore.Video.Media._ID)!!
    val dateAddedSec = long(MediaStore.Video.Media.DATE_ADDED)
    return mapOf(
      "id" to id.toString(),
      "uri" to ContentUris.withAppendedId(collection, id).toString(),
      "name" to str(MediaStore.Video.Media.DISPLAY_NAME),
      "albumId" to str(MediaStore.Video.Media.BUCKET_ID),
      "albumName" to str(MediaStore.Video.Media.BUCKET_DISPLAY_NAME),
      // DATE_TAKEN is ms since epoch; fall back to DATE_ADDED (seconds) when missing.
      "takenAt" to (long(MediaStore.Video.Media.DATE_TAKEN)?.toDouble() ?: dateAddedSec?.let { it * 1000.0 }),
      "modifiedAt" to long(MediaStore.Video.Media.DATE_MODIFIED)?.let { it * 1000.0 },
      "durationMs" to long(MediaStore.Video.Media.DURATION)?.toDouble(),
      "width" to long(MediaStore.Video.Media.WIDTH)?.toDouble(),
      "height" to long(MediaStore.Video.Media.HEIGHT)?.toDouble(),
      "rotation" to long(MediaStore.Video.Media.ORIENTATION)?.toDouble(),
      "sizeBytes" to long(MediaStore.Video.Media.SIZE)?.toDouble(),
      "mime" to str(MediaStore.Video.Media.MIME_TYPE),
      "generation" to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        long(MediaStore.MediaColumns.GENERATION_MODIFIED)?.toDouble() else null)
    )
  }

  companion object {
    private val VIDEO_COLUMNS: Array<String> = buildList {
      add(MediaStore.Video.Media._ID)
      add(MediaStore.Video.Media.DISPLAY_NAME)
      add(MediaStore.Video.Media.BUCKET_ID)
      add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
      add(MediaStore.Video.Media.DATE_TAKEN)
      add(MediaStore.Video.Media.DATE_ADDED)
      add(MediaStore.Video.Media.DATE_MODIFIED)
      add(MediaStore.Video.Media.DURATION)
      add(MediaStore.Video.Media.WIDTH)
      add(MediaStore.Video.Media.HEIGHT)
      add(MediaStore.Video.Media.ORIENTATION)
      add(MediaStore.Video.Media.SIZE)
      add(MediaStore.Video.Media.MIME_TYPE)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) add(MediaStore.MediaColumns.GENERATION_MODIFIED)
    }.toTypedArray()

    /** Parses ISO 6709 strings such as "+32.0853+034.7818/" or "+32.0853+034.7818+010.000/". */
    fun parseIso6709(s: String?): Pair<Double, Double>? {
      if (s.isNullOrBlank()) return null
      val m = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(s) ?: return null
      val lat = m.groupValues[1].toDoubleOrNull() ?: return null
      val lng = m.groupValues[2].toDoubleOrNull() ?: return null
      if (lat == 0.0 && lng == 0.0) return null
      if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
      return lat to lng
    }
  }
}
