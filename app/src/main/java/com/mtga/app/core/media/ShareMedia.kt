package com.mtga.app.core.media

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import coil3.SingletonImageLoader
import com.mtga.app.core.security.MediaCheck
import java.io.File
import java.io.InputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A picture, or a film already saved, handed to another app through Android's share sheet: the file itself, never its
 * address. It is read from the phone alone, our saved copy or what Coil kept when it was shown, so nothing is
 * downloaded twice. What it is comes from its first bytes (MediaCheck, then [getType]), never from its name, and a
 * file that is neither a picture nor a film is not shared.
 *
 * The app's manifest declares androidx's FileProvider under "<package>.shared", not exported, with one cache path:
 * shared/. The other app gets one file, to read, for as long as Android's grant lasts.
 *
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/lib/media/manip.ts#shareImageModal
 * Changed: no download and no turn into JPEG (the picture leaves as it came).
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.
 */
object ShareMedia {

    /** Opens the share sheet on the media at [uri]: a path, a content address, or a web address Coil has shown. False when it is not on the phone. */
    suspend fun shareImageModal(context: Context, uri: String): Boolean {
        val imagePath = withContext(Dispatchers.IO) {
            runCatching {
                openImage(context, uri)?.use { input -> moveToPermanentPath(input, prepareShareDirectory(context)) }
            }.getOrNull()
        } ?: return false
        return runCatching {
            val shared = FileProvider.getUriForFile(context, context.packageName + AUTHORITY, imagePath.first)
            context.startActivity(Intent.createChooser(shareIntent(shared, imagePath.second), null))
        }.isSuccess
    }

    // The grant goes with the clip: the sheet hands the target the clip's addresses.
    // https://github.com/androidx/androidx/blob/androidx-main/core/core/src/main/java/androidx/core/content/FileProvider.java#getUriForFile
    // not ported: getUriForFile (platform: androidx's library, called above)
    internal fun shareIntent(uri: Uri, mimeType: String): Intent =
        Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri(null, uri) }

    // https://raw.githubusercontent.com/coil-kt/coil/main/coil-core/src/commonMain/kotlin/coil3/disk/DiskCache.kt#openSnapshot
    // not ported: openSnapshot (platform: Coil's library, called here)
    private fun openImage(context: Context, uri: String): InputStream? {
        if (uri.startsWith("/")) return File(uri).inputStream()
        if (uri.startsWith("content://")) return context.contentResolver.openInputStream(Uri.parse(uri))
        val snapshot = SingletonImageLoader.get(context).diskCache?.openSnapshot(uri) ?: return null
        return object : java.io.FilterInputStream(snapshot.data.toFile().inputStream()) {
            override fun close() {
                super.close()
                snapshot.close()
            }
        }
    }

    // The file of the last share stays after the sheet closes, a target may read it late. It goes at the next share.
    // https://raw.githubusercontent.com/bluesky-social/social-app/main/src/lib/media/manip.ts#prepareShareDirectory
    internal fun prepareShareDirectory(context: Context): File {
        val directory = File(context.cacheDir, "shared")
        if (directory.exists()) directory.listFiles()?.forEach { entry -> safeDelete(entry) } else directory.mkdirs()
        return directory
    }

    // https://raw.githubusercontent.com/bluesky-social/social-app/main/src/lib/media/manip.ts#safeDelete
    private fun safeDelete(path: File) {
        runCatching { if (path.isDirectory) path.deleteRecursively() else path.delete() }
    }

    /** The copy in [directory] under the extension its bytes call for, with its type, or null when it is no picture or film. */
    internal fun moveToPermanentPath(input: InputStream, directory: File): Pair<File, String>? {
        // InputStream.readNBytes would be shorter, but needs Android 13.
        val buffer = ByteArray(HEAD)
        var size = 0
        while (size < HEAD) {
            val read = input.read(buffer, size, HEAD - size)
            if (read < 0) break
            size += read
        }
        val head = buffer.copyOf(size)
        val mimeType = when (MediaCheck.kind(head)) {
            MediaCheck.Kind.IMAGE -> getType(head)
            MediaCheck.Kind.VIDEO -> "video/mp4".takeIf { ByteBuffer.wrap(head).getInt(4) == FTYP_HEADER }
            else -> null
        } ?: return null
        val ext = MIME_TO_EXT.getValue(mimeType)
        val path = File(directory, "media.$ext")
        path.outputStream().use { out ->
            out.write(head)
            input.copyTo(out)
        }
        return path to mimeType
    }

    /**
     * The picture type written in the first bytes, or null. Glide tells the types with transparency and animation
     * apart (PNG_A, WEBP_A, ANIMATED_WEBP, ANIMATED_AVIF): they are the same MIME type, so one answer here.
     * https://github.com/bumptech/glide/blob/master/library/src/main/java/com/bumptech/glide/load/resource/bitmap/DefaultImageHeaderParser.java#getType
     */
    internal fun getType(head: ByteArray): String? = try {
        val reader = ByteBuffer.wrap(head)
        val firstFourBytes = reader.getInt()
        when {
            firstFourBytes ushr 16 == EXIF_MAGIC_NUMBER -> "image/jpeg"
            firstFourBytes ushr 8 == GIF_HEADER -> "image/gif"
            firstFourBytes == PNG_HEADER -> "image/png"
            // Check for AVIF/HEIF. If it is a valid FTYP box, then the firstFourBytes will be the box size.
            firstFourBytes != RIFF_HEADER -> sniffFtyp(reader, boxSize = firstFourBytes)
            else -> {
                // Bytes 4 - 7 contain length information. Skip these.
                reader.getInt()
                val thirdFourBytes = reader.getInt()
                val fourthFourBytes = reader.getInt()
                if (thirdFourBytes == WEBP_HEADER && fourthFourBytes and VP8_HEADER_MASK == VP8_HEADER) "image/webp" else null
            }
        }
    } catch (e: BufferUnderflowException) {
        null
    }

    /**
     * AVIF or HEIF, from the major brand or one of the first five minor ones.
     * https://github.com/bumptech/glide/blob/master/library/src/main/java/com/bumptech/glide/load/resource/bitmap/DefaultImageHeaderParser.java#sniffFtyp
     */
    private fun sniffFtyp(reader: ByteBuffer, boxSize: Int): String? {
        val chunkType = reader.getInt()
        if (chunkType != FTYP_HEADER) return null
        // majorBrand.
        var brand = reader.getInt()
        if (brand == AVIS_BRAND) return "image/avif"
        var avifBrandSeen = brand == AVIF_BRAND
        var heifBrandSeen = isHeifBrand(brand)
        // Skip the minor version.
        reader.getInt()
        var sizeRemaining = boxSize - 16
        if (sizeRemaining % 4 == 0) {
            var i = 0
            while (i < 5 && sizeRemaining > 0) {
                brand = reader.getInt()
                if (brand == AVIS_BRAND || brand == AVIF_BRAND) avifBrandSeen = true else if (isHeifBrand(brand)) heifBrandSeen = true
                ++i
                sizeRemaining -= 4
            }
        }
        return if (avifBrandSeen) "image/avif" else if (heifBrandSeen) "image/heif" else null
    }

    // https://github.com/bumptech/glide/blob/master/library/src/main/java/com/bumptech/glide/load/resource/bitmap/DefaultImageHeaderParser.java#isHeifBrand
    private fun isHeifBrand(brand: Int): Boolean =
        brand == HEIC_BRAND || brand == HEIX_BRAND || brand == HEVC_BRAND || brand == HEVX_BRAND || brand == MIF1_BRAND || brand == MSF1_BRAND

    private const val AUTHORITY = ".shared"
    private const val HEAD = 64

    private val MIME_TO_EXT = mapOf(
        "image/jpeg" to "jpg", "image/webp" to "webp", "image/png" to "png", "image/gif" to "gif",
        "image/avif" to "avif", "image/heif" to "heif", "video/mp4" to "mp4"
    )

    private const val GIF_HEADER = 0x474946
    private const val PNG_HEADER = 0x89504E47.toInt()
    private const val EXIF_MAGIC_NUMBER = 0xFFD8
    private const val RIFF_HEADER = 0x52494646
    private const val WEBP_HEADER = 0x57454250
    private const val VP8_HEADER = 0x56503800
    private const val VP8_HEADER_MASK = 0xFFFFFF00.toInt()
    private const val FTYP_HEADER = 0x66747970
    private const val AVIF_BRAND = 0x61766966
    private const val AVIS_BRAND = 0x61766973
    private const val HEIC_BRAND = 0x68656963
    private const val HEIX_BRAND = 0x68656978
    private const val HEVC_BRAND = 0x68657663
    private const val HEVX_BRAND = 0x68657678
    private const val MIF1_BRAND = 0x6d696631
    private const val MSF1_BRAND = 0x6d736631
}
