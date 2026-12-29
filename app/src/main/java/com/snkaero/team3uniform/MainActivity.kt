package com.snkaero.team3uniform

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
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
        fun shareXlsx(filename: String, sheetsJson: String) {
            try {
                val exportDir = File(cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()

                val file = File(exportDir, filename)
                XlsxWriter.writeFromJson(file, sheetsJson)

                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "${packageName}.fileprovider",
                    file
                )

                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "검사 3조 27년 춘하계 근무복 조사 결과")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                startActivity(Intent.createChooser(shareIntent, "엑셀(.xlsx) 파일 공유 / 저장"))
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "엑셀 생성 오류: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun sendEmailWithImageAndXlsx(
            toEmails: String,
            subject: String,
            plainBody: String,
            imageBase64: String,
            attachImage: Boolean,
            sheetsJson: String,
            attachXlsx: Boolean
        ) {
            try {
                val exportDir = File(cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()

                val uris = ArrayList<Uri>()

                if (attachImage && imageBase64.isNotBlank()) {
                    val cleanB64 = imageBase64.substringAfter("base64,", imageBase64)
                    val imgBytes = Base64.decode(cleanB64, Base64.DEFAULT)
                    val imgFile = File(exportDir, "검사3조_근무복_현황화면.png")
                    imgFile.writeBytes(imgBytes)
                    val imgUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        imgFile
                    )
                    uris.add(imgUri)
                }

                if (attachXlsx && sheetsJson.isNotBlank()) {
                    val xlsxFile = File(exportDir, "검사3조_근무복_소요조사_결과.xlsx")
                    XlsxWriter.writeFromJson(xlsxFile, sheetsJson)
                    val xlsxUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        xlsxFile
                    )
                    uris.add(xlsxUri)
                }

                val recipients = toEmails
                    .split(",", ";", " ")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toTypedArray()

                val action = if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND
                val emailIntent = Intent(action).apply {
                    type = "*/*"
                    if (recipients.isNotEmpty()) {
                        putExtra(Intent.EXTRA_EMAIL, recipients)
                    }
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, plainBody)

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
