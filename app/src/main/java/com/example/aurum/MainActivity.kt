package com.example.aurum

import android.app.DownloadManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.ViewGroup
import android.webkit.URLUtil
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.net.URLDecoder

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var dialogOpen = false
    private val prefs by lazy { getSharedPreferences("aurum", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#0D0B08"))
        root.addView(
            web,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        setContentView(root)
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = false

        web.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    askAddress("تعذّر الاتصال. تأكد أن Aurum شغّال على الكمبيوتر وأن الموبايل على نفس الواي فاي، ثم أدخل العنوان.")
                }
            }
        }

        web.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            var name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
                .find(contentDisposition ?: "")
                ?.let { name = URLDecoder.decode(it.groupValues[1], "UTF-8") }
            name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")

            val request = DownloadManager.Request(Uri.parse(url))
                .setMimeType(mimeType)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            Toast.makeText(this, "بدأ التنزيل، تابعه من شريط الإشعارات", Toast.LENGTH_LONG).show()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        val saved = prefs.getString("addr", null)
        if (saved == null) {
            askAddress("اكتب العنوان الذي ظهر في نافذة Aurum على الكمبيوتر (يبدأ بـ 192.168).")
        } else {
            web.loadUrl("http://$saved")
        }
    }

    private fun askAddress(message: String) {
        if (dialogOpen) return
        dialogOpen = true
        val input = EditText(this).apply {
            hint = "192.168.1.5:8080"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(prefs.getString("addr", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("عنوان Aurum")
            .setMessage(message)
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("اتصال") { _, _ ->
                var a = input.text.toString().trim().removePrefix("http://").trimEnd('/')
                if (a.isNotEmpty()) {
                    if (!a.contains(":")) a += ":8080"
                    prefs.edit().putString("addr", a).apply()
                    web.loadUrl("http://$a")
                }
            }
            .setOnDismissListener { dialogOpen = false }
            .show()
    }
}
