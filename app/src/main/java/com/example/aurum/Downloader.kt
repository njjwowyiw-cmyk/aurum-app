package com.example.aurum

import android.app.Application
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File

object Downloader {

    @Volatile var state = "starting" // starting, idle, downloading, merging, saving, done, error
    @Volatile var pct = 0f
    @Volatile var eta = 0L
    @Volatile var error = ""
    @Volatile var name = ""
    @Volatile private var started = false
    @Volatile private var canceled = false
    @Volatile private var pid = ""

    private val urlRegex = Regex("^https?://\\S+\\.\\S+$", RegexOption.IGNORE_CASE)
    private val heights = setOf("4320", "2160", "1440", "1080", "720", "480")
    private val audioQ = setOf("0", "192K", "128K")

    fun init(app: Application) {
        if (started) return
        started = true
        Thread {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
                } catch (e: Exception) {
                    // no internet or update failed: keep the bundled version
                }
                state = "idle"
            } catch (e: Exception) {
                error = "تعذّر تجهيز محرك التحميل: " + (e.message ?: "").take(200)
                state = "error"
            }
        }.start()
    }

    fun json(): String {
        val p = if (pct.isNaN() || pct < 0f) 0.0 else pct.toDouble()
        return JSONObject().apply {
            put("state", state)
            put("pct", p)
            put("eta", eta)
            put("error", error)
            put("name", name)
        }.toString()
    }

    fun cancel() {
        canceled = true
        try {
            YoutubeDL.getInstance().destroyProcessById(pid)
        } catch (e: Exception) {
        }
    }

    fun start(app: Application, url: String, kind: String, q: String, compat: Boolean): String {
        if (state == "starting") return "المحرك ما زال يُجهَّز، انتظر قليلًا."
        if (state == "downloading" || state == "merging" || state == "saving") return "هناك تحميل جارٍ."
        val okQ = (kind == "video" && q in heights) || (kind == "audio" && q in audioQ)
        if (!urlRegex.matches(url.trim()) || !okQ) return "الرابط غير صالح."

        canceled = false
        pct = 0f; eta = 0L; error = ""; name = ""
        state = "downloading"
        pid = "aurum" + System.currentTimeMillis()
        val myPid = pid
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "tmp")

        Thread {
            try {
                dir.deleteRecursively()
                dir.mkdirs()
                val req = YoutubeDLRequest(url.trim())
                req.addOption("--no-playlist")
                req.addOption("--no-mtime")
                req.addOption("--retries", "infinite")
                req.addOption("--fragment-retries", "infinite")
                req.addOption("-o", dir.absolutePath + "/%(title).80s.%(ext)s")
                if (kind == "video") {
                    req.addOption("-f", "bv*[height<=$q]+ba/b[height<=$q]")
                    if (compat && q.toInt() <= 1080) {
                        req.addOption("-S", "res,vcodec:h264,acodec:m4a")
                    }
                    req.addOption("--merge-output-format", "mp4")
                } else {
                    req.addOption("-x")
                    req.addOption("--audio-format", "mp3")
                    req.addOption("--audio-quality", q)
                }

                YoutubeDL.getInstance().execute(req, myPid) { p, e, line ->
                    if (p >= 0f) {
                        pct = p
                        eta = e
                    }
                    if (line.contains("[Merger]") || line.contains("[ExtractAudio]") || line.contains("[VideoConvertor]")) {
                        state = "merging"
                    }
                }

                state = "saving"
                val f = dir.listFiles()
                    ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.endsWith(".temp") }
                    ?.maxByOrNull { it.length() }
                    ?: throw RuntimeException("لم يتم العثور على الملف بعد التحميل.")
                saveToDownloads(app, f)
                name = f.name
                state = "done"
            } catch (e: Exception) {
                if (canceled) {
                    state = "idle"
                } else {
                    val msg = e.message ?: "فشل التحميل."
                    error = if (msg.contains("Requested format is not available")) {
                        "هذه الجودة غير متوفرة لهذا الفيديو. اختر جودة أقل."
                    } else {
                        (msg.lines().lastOrNull { it.contains("ERROR") } ?: msg).take(300)
                    }
                    state = "error"
                }
            } finally {
                dir.deleteRecursively()
            }
        }.start()
        return "ok"
    }

    private fun saveToDownloads(app: Application, f: File) {
        val mime = if (f.extension.lowercase() == "mp3") "audio/mpeg" else "video/mp4"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, f.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = app.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw RuntimeException("تعذّر الحفظ في مجلد التنزيلات.")
        val out = resolver.openOutputStream(uri) ?: throw RuntimeException("تعذّر فتح ملف الحفظ.")
        out.use { o -> f.inputStream().use { it.copyTo(o, 1 shl 20) } }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
}
