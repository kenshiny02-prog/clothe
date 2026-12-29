package com.snkaero.team3uniform

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.text.HtmlCompat
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
        }

        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.loadUrl("file:///android_asset/index.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun shareCsv(filename: String, csvContent: String) {
            try {
                val exportDir = File(cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()

                val file = File(exportDir, filename)
                val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
                file.writeBytes(bom + csvContent.toByteArray(Charsets.UTF_8))

                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "${packageName}.fileprovider",
                    file
                )

                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "검사 3조 27년 춘하계 근무복 조사 결과")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                startActivity(Intent.createChooser(shareIntent, "엑셀(CSV) 파일 공유 / 저장"))
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "내보내기 오류: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun sendEmailReport(
            toEmails: String,
            subject: String,
            plainBody: String,
            htmlEmailBody: String,
            appFormHtml: String,
            attachHtmlForm: Boolean,
            csvContent: String,
            attachCsv: Boolean
        ) {
            try {
                val exportDir = File(cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()

                val uris = ArrayList<Uri>()

                if (attachHtmlForm && appFormHtml.isNotBlank()) {
                    val htmlFile = File(exportDir, "검사3조_근무복_현황표.html")
                    htmlFile.writeText(appFormHtml, Charsets.UTF_8)
                    val htmlUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        htmlFile
                    )
                    uris.add(htmlUri)
                }

                if (attachCsv && csvContent.isNotBlank()) {
                    val csvFile = File(exportDir, "검사3조_근무복_소요조사_결과.csv")
                    val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
                    csvFile.writeBytes(bom + csvContent.toByteArray(Charsets.UTF_8))
                    val csvUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        csvFile
                    )
                    uris.add(csvUri)
                }

                val recipients = toEmails
                    .split(",", ";", " ")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toTypedArray()

                val action = if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND
                val emailIntent = Intent(action).apply {
                    type = "message/rfc822"
                    if (recipients.isNotEmpty()) {
                        putExtra(Intent.EXTRA_EMAIL, recipients)
                    }
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    if (htmlEmailBody.isNotBlank()) {
                        putExtra(
                            Intent.EXTRA_TEXT,
                            HtmlCompat.fromHtml(htmlEmailBody, HtmlCompat.FROM_HTML_MODE_LEGACY)
                        )
                        putExtra(Intent.EXTRA_HTML_TEXT, htmlEmailBody)
                    } else {
                        putExtra(Intent.EXTRA_TEXT, plainBody)
                    }

                    if (uris.size == 1) {
                        putExtra(Intent.EXTRA_STREAM, uris[0])
                    } else if (uris.size > 1) {
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                startActivity(Intent.createChooser(emailIntent, "메일 앱 선택"))
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "메일 전송 오류: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun showToast(message: String) {
            runOnUiThread {
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
