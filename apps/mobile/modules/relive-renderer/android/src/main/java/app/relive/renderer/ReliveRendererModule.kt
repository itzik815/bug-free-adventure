package app.relive.renderer

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import expo.modules.kotlin.Promise
import expo.modules.kotlin.exception.CodedException
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.io.File

private class RenderException(msg: String, cause: Throwable? = null) : CodedException(msg, cause)

/**
 * Renders a storyboard into a vertical 1080×1920 MP4 using Media3 Transformer
 * (hardware decoding/encoding). Original videos are only read, never changed.
 */
@OptIn(UnstableApi::class)
class ReliveRendererModule : Module() {
  private val context: Context
    get() = appContext.reactContext ?: throw Exceptions.ReactContextLost()

  private val main = Handler(Looper.getMainLooper())
  private var current: Transformer? = null

  override fun definition() = ModuleDefinition {
    Name("ReliveRenderer")
    Events("onRenderProgress")

    /** Directory where finished reels live (inside the app's private storage). */
    Function("reelsDir") {
      File(context.filesDir, "reels").apply { mkdirs() }.absolutePath
    }

    /**
     * spec = { id, outputPath, width, height, title, subtitle,
     *          grade: { saturation, contrast, red, green, blue },
     *          segments: [{ uri, startMs, endMs }] }
     * Resolves { path, durationMs, sizeBytes }.
     */
    AsyncFunction("renderReel") { spec: Map<String, Any?>, promise: Promise ->
      val id = spec["id"] as? String ?: ""
      val out = spec["outputPath"] as? String ?: throw RenderException("outputPath missing")
      val width = (spec["width"] as? Number)?.toInt() ?: 1080
      val height = (spec["height"] as? Number)?.toInt() ?: 1920
      @Suppress("UNCHECKED_CAST")
      val segments = (spec["segments"] as? List<Map<String, Any?>>).orEmpty()
      if (segments.isEmpty()) throw RenderException("No segments to render")
      @Suppress("UNCHECKED_CAST")
      val grade = spec["grade"] as? Map<String, Any?> ?: emptyMap()
      val title = spec["title"] as? String ?: ""
      val subtitle = spec["subtitle"] as? String ?: ""

      File(out).parentFile?.mkdirs()
      File(out).delete()

      val common = buildCommonEffects(width, height, grade)
      val items = segments.mapIndexed { i, s ->
        val clip = MediaItem.ClippingConfiguration.Builder()
          .setStartPositionMs((s["startMs"] as Number).toLong())
          .setEndPositionMs((s["endMs"] as Number).toLong())
          .build()
        val mediaItem = MediaItem.Builder()
          .setUri(Uri.parse(s["uri"] as String))
          .setClippingConfiguration(clip)
          .build()
        val effects = if (i == 0 && title.isNotBlank()) {
          common + OverlayEffect(ImmutableList.of<TextureOverlay>(titleOverlay(width, title, subtitle)))
        } else common
        EditedMediaItem.Builder(mediaItem)
          .setEffects(Effects(emptyList(), effects))
          .build()
      }

      // Audio + video from every clip; clips without sound get silence.
      val sequence = EditedMediaItemSequence.withAudioAndVideoFrom(items)
      val composition = Composition.Builder(sequence).build()

      main.post {
        try {
          val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
              override fun onCompleted(composition: Composition, result: ExportResult) {
                current = null
                val f = File(out)
                promise.resolve(
                  mapOf(
                    "path" to out,
                    "durationMs" to result.approximateDurationMs.toDouble(),
                    "sizeBytes" to f.length().toDouble()
                  )
                )
              }

              override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                current = null
                File(out).delete()
                promise.reject(RenderException("Render failed: ${e.errorCodeName}: ${e.message}", e))
              }
            })
            .build()
          current = transformer
          transformer.start(composition, out)
          pollProgress(transformer, id)
        } catch (e: Exception) {
          current = null
          promise.reject(RenderException("Could not start render: ${e.message}", e))
        }
      }
    }

    AsyncFunction("cancelRender") {
      main.post {
        current?.cancel()
        current = null
      }
    }

    /** Copies a finished reel into the gallery (Movies/RELIVE). Returns its content:// uri. */
    AsyncFunction("saveToGallery") { path: String, displayName: String ->
      val resolver = context.contentResolver
      val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/RELIVE")
        put(MediaStore.Video.Media.IS_PENDING, 1)
      }
      val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: throw RenderException("Could not create gallery entry")
      try {
        resolver.openOutputStream(uri)?.use { os -> File(path).inputStream().use { it.copyTo(os) } }
          ?: throw RenderException("Could not write to gallery")
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
      } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw RenderException("Saving failed: ${e.message}", e)
      }
      uri.toString()
    }

    /** Opens the system share sheet for a gallery uri (content://). */
    AsyncFunction("share") { contentUri: String, title: String ->
      val send = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, Uri.parse(contentUri))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      val chooser = Intent.createChooser(send, title).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      (appContext.currentActivity ?: context).startActivity(chooser)
    }

    AsyncFunction("deleteFile") { path: String ->
      File(path).delete()
    }
  }

  private fun pollProgress(transformer: Transformer, id: String) {
    val holder = ProgressHolder()
    val tick = object : Runnable {
      override fun run() {
        if (current !== transformer) return
        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
          sendEvent("onRenderProgress", mapOf("id" to id, "progress" to holder.progress / 100.0))
        }
        main.postDelayed(this, 300)
      }
    }
    main.post(tick)
  }

  /** 9:16 crop + gentle color grade, applied to every segment. */
  private fun buildCommonEffects(width: Int, height: Int, grade: Map<String, Any?>): List<Effect> {
    fun f(key: String, def: Float) = (grade[key] as? Number)?.toFloat() ?: def
    val list = mutableListOf<Effect>(
      Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
    )
    val sat = f("saturation", 0f)
    if (sat != 0f) list.add(HslAdjustment.Builder().adjustSaturation(sat).build())
    val con = f("contrast", 0f)
    if (con != 0f) list.add(Contrast(con.coerceIn(-1f, 1f)))
    val r = f("red", 1f)
    val g = f("green", 1f)
    val b = f("blue", 1f)
    if (r != 1f || g != 1f || b != 1f) {
      list.add(RgbAdjustment.Builder().setRedScale(r).setGreenScale(g).setBlueScale(b).build())
    }
    return list
  }

  /** Hebrew title card drawn with Android's text engine (full RTL/bidi support), centered low on screen. */
  private fun titleOverlay(frameWidth: Int, title: String, subtitle: String): BitmapOverlay {
    val w = frameWidth
    val pad = (w * 0.08f).toInt()
    val textW = w - pad * 2

    val titlePaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      textSize = w * 0.075f
      typeface = Typeface.create("sans-serif", Typeface.BOLD)
      setShadowLayer(w * 0.012f, 0f, w * 0.003f, Color.argb(170, 0, 0, 0))
    }
    val subPaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
      color = Color.argb(235, 255, 255, 255)
      textSize = w * 0.042f
      typeface = Typeface.create("sans-serif", Typeface.NORMAL)
      setShadowLayer(w * 0.01f, 0f, w * 0.003f, Color.argb(170, 0, 0, 0))
    }
    val t = StaticLayout.Builder.obtain(title, 0, title.length, titlePaint, textW)
      .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).build()
    val st = StaticLayout.Builder.obtain(subtitle, 0, subtitle.length, subPaint, textW)
      .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).build()
    val gap = (w * 0.02f).toInt()
    val h = t.height + (if (subtitle.isNotBlank()) gap + st.height else 0) + pad
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.save()
    c.translate(pad.toFloat(), pad / 2f)
    t.draw(c)
    if (subtitle.isNotBlank()) {
      c.translate(0f, (t.height + gap).toFloat())
      st.draw(c)
    }
    c.restore()
    val settings = StaticOverlaySettings.Builder()
      .setBackgroundFrameAnchor(0f, -0.55f)
      .setOverlayFrameAnchor(0f, 0f)
      .build()
    return BitmapOverlay.createStaticBitmapOverlay(bmp, settings)
  }
}
