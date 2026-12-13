package dev.t1m3.qplayer.desktop.kmp.artwork

import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import dev.t1m3.qplayer.app.bridge.PlaybackState
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.StorageFiles
import dev.t1m3.qplayer.util.Logger
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

private const val FRAME_SIZE = 360
private const val FPS = 30

@Composable
internal fun DesktopMotionCover(
    playback: PlaybackState,
    modifier: Modifier,
    frameSize: Int = FRAME_SIZE,
    fps: Int = FPS,
) {
    val title = playback.title
    val artist = playback.artist
    val album = playback.album
    val track = playback.queue.getOrNull(playback.currentIndex)
    val mediaId = track?.mediaId ?: playback.currentMediaId
    val providerId = track?.providerId.orEmpty()
    if (
        artist.isBlank() ||
            (album.isBlank() && title.isBlank()) ||
            mediaId.startsWith("bili:") ||
            providerId == "bili" ||
            providerId == "bilibili"
    )
        return
    key(track?.key ?: mediaId, album, artist, title) {
        MotionArtworkVideo(
            playing = playback.playing,
            modifier = modifier,
            width = frameSize,
            height = frameSize,
            fps = fps,
        ) {
            // 与手机端 md3e 一致默认使用 us 商店（华语歌手在 DesktopMotionCatalog 中自动优先 cn）
            val cover = DesktopMotionCatalog.resolve(album, artist, title, "us")
            listOfNotNull(cover?.square, cover?.tall)
        }
    }
}

@Composable
internal fun MotionArtworkVideo(
    playing: Boolean,
    modifier: Modifier,
    width: Int = FRAME_SIZE,
    height: Int = FRAME_SIZE,
    fps: Int = FPS,
    urls: suspend () -> List<String>,
) {
    val active = rememberUpdatedState(playing)
    key(width, height, fps) {
        var frame by remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(Unit) {
            try {
                withContext(Dispatchers.IO) {
                    for (url in urls().filter(String::isNotBlank).distinct()) {
                        try {
                            val clip = cachedClip(url, width)
                            Logger.info("motion-artwork: playing {} ({}x{} @{}fps)", clip.name, width, height, fps)
                            playFrames(
                                clip,
                                width,
                                height,
                                fps,
                                { active.value },
                                { snapshotFlow { active.value }.first { it } },
                            ) {
                                frame = it
                            }
                            break
                        } catch (e: IOException) {
                            currentCoroutineContext().ensureActive()
                            frame = null
                            Logger.warn("motion-artwork: playback failed: {}", e.message)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                frame = null
                Logger.warn("motion-artwork: unavailable ({}): {}", failure.javaClass.simpleName, failure.message)
            }
        }
        frame?.let {
            Image(it, null, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
    }
}

private val decoder: String by lazy {
    val windows = System.getProperty("os.name").startsWith("Windows")
    val name = if (windows) "ffmpeg.exe" else "ffmpeg"
    val resource =
        DesktopMotionCatalog::class.java.getResourceAsStream("/motion-decoder/$name")
            ?: throw IOException("Missing motion artwork decoder for this platform")
    resource.use { input ->
        val file =
            Files.createTempFile("qplayer-artwork-", if (windows) ".exe" else ".bin").toFile()
        file.deleteOnExit()
        file.outputStream().use { input.copyTo(it) }
        if (!windows && !file.setExecutable(true, true))
            throw IOException("Unable to start artwork decoder")
        file.absolutePath
    }
}

/** Kill the child even when cancellation arrives during a blocking pipe read or waitFor. */
private suspend fun <T> withDecoder(args: List<String>, run: suspend (Process) -> T): T =
    coroutineScope {
        val process =
            ProcessBuilder(listOf(decoder, "-nostdin", "-hide_banner", "-loglevel", "error") + args)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        val guard =
            launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    process.destroyForcibly()
                }
            }
        try {
            run(process)
        } finally {
            process.destroyForcibly()
            guard.cancel()
            process.inputStream.close()
            process.outputStream.close()
        }
    }

private suspend fun cachedClip(url: String, width: Int): File {
    val dir = Files.createDirectories(AppDirs.cacheDir().resolve("motion-artwork")).toFile()
    // v2 cache key supersedes earlier FFmpeg HLS byte-range truncated (~3-6 s) clips.
    val hash =
        MessageDigest.getInstance("SHA-256")
            .digest((if (width > 480) "$url|wide|v2" else "$url|v2").toByteArray())
            .joinToString("") { "%02x".format(it) }
    val clip = File(dir, "$hash.mp4")
    if (clip.length() > 0) {
        clip.setLastModified(System.currentTimeMillis())
        return clip
    }
    val variant = DesktopMotionCatalog.mediaVariant(url, maxOf(480, width))
    val temp = Files.createTempFile(dir.toPath(), ".cover-", ".mp4")
    try {
        val directMp4 = runCatching { DesktopMotionCatalog.directSingleFileMp4(variant) }.getOrNull()
        if (directMp4 != null) {
            val bytes = DesktopMotionCatalog.fetch(directMp4, maxBytes = 24 * 1024 * 1024)
            if (bytes.isEmpty()) throw IOException("empty motion mp4 response")
            Files.write(temp, bytes)
            Logger.info("motion-artwork: downloaded full fMP4 {} ({} KB)", clip.name, bytes.size / 1024)
        } else {
            val args =
                listOf(
                    "-protocol_whitelist",
                    "https,tls,tcp,httpproxy,crypto",
                    "-rw_timeout",
                    "12000000",
                    "-i",
                    variant,
                    "-map",
                    "0:v:0",
                    "-an",
                    "-sn",
                    "-dn",
                    "-c:v",
                    "copy",
                    "-t",
                    "90",
                    "-fs",
                    "24M",
                    "-y",
                    temp.toString(),
                )
            withDecoder(args) {
                if (it.waitFor() != 0 || Files.size(temp) == 0L)
                    throw IOException("video download failed")
            }
        }
        currentCoroutineContext().ensureActive()
        StorageFiles.replace(temp, clip.toPath())
        var used = clip.length()
        for (other in
            dir.listFiles()
                .orEmpty()
                .filter { it != clip && it.extension == "mp4" && !it.name.startsWith(".") }
                .sortedByDescending(File::lastModified)) {
            used += other.length()
            if (used > 192L * 1024 * 1024) other.delete()
        }
        return clip
    } finally {
        Files.deleteIfExists(temp)
    }
}

private suspend fun playFrames(
    clip: File,
    width: Int,
    height: Int,
    fps: Int,
    isPlaying: () -> Boolean,
    awaitPlaying: suspend () -> Unit,
    emit: (ImageBitmap) -> Unit,
) {
    val decodeThreads = if (width >= 640) "2" else "1"
    val args =
        listOf(
            "-threads",
            decodeThreads,
            "-stream_loop",
            "-1",
            "-i",
            clip.absolutePath,
            "-map",
            "0:v:0",
            "-an",
            "-vf",
            "fps=$fps,scale=$width:$height:force_original_aspect_ratio=increase:flags=fast_bilinear,crop=$width:$height",
            "-pix_fmt",
            "bgra",
            "-f",
            "rawvideo",
            "pipe:1",
        )
    withDecoder(args) { child ->
        val info = ImageInfo.makeN32(width, height, ColorAlphaType.OPAQUE)
        val bytes = ByteArray(width * height * 4)
        val input = DataInputStream(child.inputStream)
        val frameIntervalNs = 1_000_000_000L / fps.coerceAtLeast(1)
        var nextFrameNs = System.nanoTime()
        while (currentCoroutineContext().isActive) {
            input.readFully(bytes)
            val bitmap = Bitmap()
            check(bitmap.installPixels(info, bytes, width * 4))
            bitmap.setImmutable()
            emit(bitmap.asComposeImageBitmap())
            nextFrameNs += frameIntervalNs
            val now = System.nanoTime()
            val waitMs = (nextFrameNs - now) / 1_000_000L
            if (waitMs > 1L) {
                delay(waitMs)
            } else if (now - nextFrameNs > frameIntervalNs * 3L) {
                nextFrameNs = now
            }
            if (!isPlaying()) {
                awaitPlaying()
                nextFrameNs = System.nanoTime()
            }
        }
    }
}
