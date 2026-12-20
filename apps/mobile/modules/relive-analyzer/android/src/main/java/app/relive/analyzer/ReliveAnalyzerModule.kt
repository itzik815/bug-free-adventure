package app.relive.analyzer

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import expo.modules.kotlin.exception.CodedException
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private class AnalyzeException(msg: String, cause: Throwable? = null) : CodedException(msg, cause)

/**
 * On-device video analysis. Samples frames across a video and measures, per frame:
 * sharpness, brightness, motion since the previous sample, faces and smiles.
 *
 * Read-only; nothing leaves the device (face detection uses ML Kit's bundled model).
 */
class ReliveAnalyzerModule : Module() {
  private val context: Context
    get() = appContext.reactContext ?: throw Exceptions.ReactContextLost()

  private var detector: FaceDetector? = null

  private fun faceDetector(): FaceDetector =
    detector ?: FaceDetection.getClient(
      FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
        .setMinFaceSize(0.08f)
        .build()
    ).also { detector = it }

  override fun definition() = ModuleDefinition {
    Name("ReliveAnalyzer")

    OnDestroy {
      detector?.close()
      detector = null
    }

    /**
     * Analyzes one video. [samples] frames are taken evenly across the video.
     * Returns { durationMs, samples: [{ t, sharp, bright, motion, faces, smile, faceArea }] }.
     */
    AsyncFunction("analyzeVideo") { id: String, samples: Int ->
      val uri = ContentUris.withAppendedId(
        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), id.toLong()
      )
      val retriever = MediaMetadataRetriever()
      try {
        try {
          retriever.setDataSource(context, uri)
        } catch (e: Exception) {
          throw AnalyzeException("Cannot open video $id", e)
        }
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val n = samples.coerceIn(1, 120)
        val out = ArrayList<Map<String, Any>>(n)
        var prevGray: FloatArray? = null

        for (k in 0 until n) {
          val tMs = if (durationMs > 0) (durationMs * (k + 0.5) / n).toLong() else 0L
          val frame: Bitmap = retriever.getScaledFrameAtTime(
            tMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, FACE_SIZE, FACE_SIZE
          ) ?: continue
          try {
            val gray = toGray(frame, GRAY_W)
            val sharp = laplacianVariance(gray.first, gray.second, gray.third)
            val bright = gray.first.average().toFloat()
            val motion = prevGray?.let { meanAbsDiff(it, gray.first) } ?: 0f
            prevGray = gray.first

            var faces = 0
            var smile = 0f
            var faceArea = 0f
            try {
              val result = Tasks.await(
                faceDetector().process(InputImage.fromBitmap(frame, 0)), 5, TimeUnit.SECONDS
              )
              faces = result.size
              val frameArea = (frame.width * frame.height).toFloat()
              for (f in result) {
                f.smilingProbability?.let { smile = max(smile, it) }
                faceArea = max(faceArea, f.boundingBox.width() * f.boundingBox.height() / frameArea)
              }
            } catch (_: Exception) {
              // Face detection failure shouldn't fail the whole analysis.
            }

            out.add(
              mapOf(
                "t" to tMs.toDouble(),
                "sharp" to sharp.toDouble(),
                "bright" to bright.toDouble(),
                "motion" to motion.toDouble(),
                "faces" to faces,
                "smile" to smile.toDouble(),
                "faceArea" to min(1f, faceArea).toDouble()
              )
            )
          } finally {
            frame.recycle()
          }
        }
        mapOf("durationMs" to durationMs.toDouble(), "samples" to out)
      } finally {
        try { retriever.release() } catch (_: Exception) {}
      }
    }
  }

  companion object {
    /** Longest side for face detection. */
    const val FACE_SIZE = 480
    /** Width of the grayscale frame used for sharpness and motion. */
    const val GRAY_W = 128

    /** Returns (luma 0..1, width, height). */
    fun toGray(src: Bitmap, targetW: Int): Triple<FloatArray, Int, Int> {
      val w = min(targetW, src.width)
      val h = max(1, (src.height.toFloat() * w / src.width).roundToInt())
      val small = Bitmap.createScaledBitmap(src, w, h, true)
      val px = IntArray(w * h)
      small.getPixels(px, 0, w, 0, 0, w, h)
      if (small !== src) small.recycle()
      val g = FloatArray(w * h)
      for (i in px.indices) {
        val c = px[i]
        val r = (c shr 16) and 0xff
        val gr = (c shr 8) and 0xff
        val b = c and 0xff
        g[i] = (0.299f * r + 0.587f * gr + 0.114f * b) / 255f
      }
      return Triple(g, w, h)
    }

    /** Variance of the 4-neighbour Laplacian, on a 0..255 scale. */
    fun laplacianVariance(g: FloatArray, w: Int, h: Int): Float {
      if (w < 3 || h < 3) return 0f
      var sum = 0.0
      var sumSq = 0.0
      var n = 0
      for (y in 1 until h - 1) {
        for (x in 1 until w - 1) {
          val i = y * w + x
          val lap = (4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]) * 255f
          sum += lap
          sumSq += lap * lap
          n++
        }
      }
      val mean = sum / n
      return (sumSq / n - mean * mean).toFloat()
    }

    fun meanAbsDiff(a: FloatArray, b: FloatArray): Float {
      if (a.size != b.size) return 0f
      var s = 0f
      for (i in a.indices) s += abs(a[i] - b[i])
      return s / a.size
    }
  }
}
