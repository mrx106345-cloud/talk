package com.offline.meetingnotes.data.stt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Locates the bundled models. Models ship as assets (noCompress) and are copied once into
 * app-private storage, because the native layer needs real file paths it can mmap.
 *
 * Two models: the Shruti Odia pack (Odia, English and the two mixed, 51.4 MB) and the
 * NeMo TitaNet-small speaker embedding model (40.2 MB) used for diarization.
 *
 * Copies go to a `.part` file and are renamed into place, so an interrupted copy can never
 * leave a truncated model behind. The `.ready` marker records each file's expected size;
 * any mismatch triggers a full re-copy.
 */
class ModelStore(private val context: Context) {

    data class Paths(
        val preprocessor: String,
        val encoder: String,
        val uncachedDecoder: String,
        val cachedDecoder: String,
        val tokens: String,
        val vad: String,
        val speakerEmbedding: String,
    )

    private data class Spec(val asset: String, val dest: String)

    private val specs = listOf(
        Spec("models/shruti-odia/preprocess.onnx", "shruti-preprocess.onnx"),
        Spec("models/shruti-odia/encode.onnx", "shruti-encode.onnx"),
        Spec("models/shruti-odia/uncached_decode.onnx", "shruti-uncached-decode.onnx"),
        Spec("models/shruti-odia/cached_decode.onnx", "shruti-cached-decode.onnx"),
        Spec("models/shruti-odia/tokens.txt", "shruti-tokens.txt"),
        Spec("models/silero_vad.onnx", "silero_vad.onnx"),
        Spec("models/nemo_en_titanet_small.onnx", "speaker-embedding.onnx"),
    )

    private val modelsDir: File get() = File(context.filesDir, "models").apply { mkdirs() }
    private val marker: File get() = File(modelsDir, ".ready")

    /** Copies missing or corrupt models and reports progress 0..1. Safe to call repeatedly. */
    suspend fun prepare(onProgress: (Float) -> Unit = {}): Paths = withContext(Dispatchers.IO) {
        if (!isValid()) {
            marker.delete()
            specs.forEachIndexed { index, spec ->
                copyAsset(spec)
                onProgress((index + 1).toFloat() / specs.size)
            }
            writeMarker()
        }

        Paths(
            preprocessor = File(modelsDir, "shruti-preprocess.onnx").absolutePath,
            encoder = File(modelsDir, "shruti-encode.onnx").absolutePath,
            uncachedDecoder = File(modelsDir, "shruti-uncached-decode.onnx").absolutePath,
            cachedDecoder = File(modelsDir, "shruti-cached-decode.onnx").absolutePath,
            tokens = File(modelsDir, "shruti-tokens.txt").absolutePath,
            vad = File(modelsDir, "silero_vad.onnx").absolutePath,
            speakerEmbedding = File(modelsDir, "speaker-embedding.onnx").absolutePath,
        )
    }

    /** True when the marker exists and every model file matches its recorded size. */
    private fun isValid(): Boolean {
        val expected = readMarker() ?: return false
        return specs.all { spec ->
            val file = File(modelsDir, spec.dest)
            file.isFile && file.length() == (expected[spec.dest] ?: -1L)
        }
    }

    private fun copyAsset(spec: Spec) {
        val dest = File(modelsDir, spec.dest)
        val tmp = File(modelsDir, spec.dest + ".part")
        tmp.delete()
        try {
            context.assets.open(spec.asset).use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE * 8) }
            }
            if (!tmp.renameTo(dest)) {
                // renameTo can fail across filesystems; same-dir rename normally succeeds.
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        } finally {
            tmp.delete()
        }
    }

    /** Marker body: one "dest size" pair per line. Anything else (e.g. the old "ok") is stale. */
    private fun writeMarker() {
        val body = specs.joinToString("\n") { spec ->
            "${spec.dest} ${File(modelsDir, spec.dest).length()}"
        }
        marker.writeText(body)
    }

    private fun readMarker(): Map<String, Long>? {
        if (!marker.isFile) return null
        val out = HashMap<String, Long>()
        for (line in marker.readText().lineSequence()) {
            val parts = line.trim().split(' ')
            if (parts.size != 2) return null
            val size = parts[1].toLongOrNull() ?: return null
            out[parts[0]] = size
        }
        return out
    }
}
