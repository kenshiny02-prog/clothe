package com.snkaero.team3uniform

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val pendingBackupFileName = "pending_backup.json"

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleImportedFile(uri)
        }
    }

    private val backupImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleBackupFile(uri)
        }
    }

    private val backupSaveLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            writePendingBackupToUri(uri)
        }
    }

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

    private fun getFileName(uri: Uri): String {
        var name = ""
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && idx >= 0) {
                name = cursor.getString(idx) ?: ""
            }
        }
        return name
    }

    private fun handleImportedFile(uri: Uri) {
        try {
            val fileName = getFileName(uri).lowercase()
            val isXlsx = fileName.endsWith(".xlsx")
            val inputStream = contentResolver.openInputStream(uri)
            if (inputStream == null) {
                Toast.makeText(this, "파일을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
                return
            }
            val rowsJson = inputStream.use { XlsxReader.parseToRowsJson(it, isXlsx) }
            val quoted = JSONObject.quote(rowsJson)
            runOnUiThread {
                webView.evaluateJavascript("window.onImportFileResult($quoted);", null)
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "파일 읽기 오류: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun handleBackupFile(uri: Uri) {
        try {
            val rawText = contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            }
            val cleanText = rawText?.removePrefix("\uFEFF") ?: ""
            if (cleanText.isBlank()) {
                Toast.makeText(this, "백업 파일 내용이 비어 있습니다.", Toast.LENGTH_SHORT).show()
                return
            }
            val quoted = JSONObject.quote(cleanText)
            runOnUiThread {
                webView.evaluateJavascript("window.onRestoreBackupResult($quoted);", null)
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "백업 파일 읽기 오류: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun writePendingBackupToUri(uri: Uri) {
        try {
            val exportDir = File(cacheDir, "exports")
            val pendingFile = File(exportDir, pendingBackupFileName)
            if (!pendingFile.exists()) {
                Toast.makeText(this, "저장할 백업 데이터를 찾지 못했습니다.", Toast.LENGTH_SHORT).show()
                return
            }
            val bytes = pendingFile.readBytes()
            contentResolver.openOutputStream(uri)?.use { os ->
                os.write(bytes)
                os.flush()
            } ?: run {
                Toast.makeText(this, "파일 저장 경로를 열 수 없습니다.", Toast.LENGTH_SHORT).show()
                return
            }
            runOnUiThread {
                webView.evaluateJavascript("window.onBackupSaved();", null)
                Toast.makeText(this, "백업 파일이 저장되었습니다.", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "백업 저장 오류: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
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
        fun openImportFilePicker() {
            runOnUiThread {
                filePickerLauncher.launch(
                    arrayOf(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "text/csv",
                        "text/comma-separated-values",
                        "text/plain",
                        "*/*"
                    )
                )
            }
        }

        @JavascriptInterface
        fun saveJsonBackupToFile(filename: String, jsonContent: String) {
            try {
                val exportDir = File(cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()
                val pendingFile = File(exportDir, pendingBackupFileName)
                pendingFile.writeText(jsonContent, Charsets.UTF_8)
                runOnUiThread {
                    backupSaveLauncher.launch(filename)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "백업 준비 오류: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun shareJsonBackup(filename: String, jsonContent: String) {
            try {
                val exportDir = File(cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()

                val safeName = if (filename.endsWith(".json")) filename else "$filename.json"
                val file = File(exportDir, safeName)
                file.writeText(jsonContent, Charsets.UTF_8)

                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "${packageName}.fileprovider",
                    file
                )

                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "*/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "S&K항공 피복지급 전체 백업 ($safeName)")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                runOnUiThread {
                    webView.evaluateJavascript("window.onBackupSaved();", null)
                }
                startActivity(Intent.createChooser(shareIntent, "백업(.json) 파일 공유 / 저장"))
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "백업 공유 오류: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun openBackupFilePicker() {
            runOnUiThread {
                backupImportLauncher.launch(arrayOf("*/*"))
            }
        }

        @JavascriptInterface
        fun copyToClipboard(label: String, text: String) {
            runOnUiThread {
                try {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
                    Toast.makeText(this@MainActivity, "백업 JSON 텍스트가 복사되었습니다.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "복사 오류: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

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
                    putExtra(Intent.EXTRA_SUBJECT, "S&K항공 피복지급 현황")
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
            attachXlsx: Boolean,
            backupFilename: String,
            backupJson: String,
            attachBackup: Boolean
        ) {
            try {
                val exportDir = File(cacheDir, "exports")
                if (!exportDir.exists()) exportDir.mkdirs()

                val uris = ArrayList<Uri>()

                if (attachImage && imageBase64.isNotBlank()) {
                    val cleanB64 = imageBase64.substringAfter("base64,", imageBase64)
                    val imgBytes = Base64.decode(cleanB64, Base64.DEFAULT)
                    val imgFile = File(exportDir, "SNK_피복지급_현황화면.png")
                    imgFile.writeBytes(imgBytes)
                    val imgUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        imgFile
                    )
                    uris.add(imgUri)
                }

                if (attachXlsx && sheetsJson.isNotBlank()) {
                    val xlsxFile = File(exportDir, "SNK_피복지급_현황.xlsx")
                    XlsxWriter.writeFromJson(xlsxFile, sheetsJson)
                    val xlsxUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        xlsxFile
                    )
                    uris.add(xlsxUri)
                }

                if (attachBackup && backupJson.isNotBlank()) {
                    val safeName = if (backupFilename.endsWith(".json")) backupFilename else "SNK_피복지급_백업.json"
                    val bFile = File(exportDir, safeName)
                    bFile.writeText(backupJson, Charsets.UTF_8)
                    val bUri = FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        bFile
                    )
                    uris.add(bUri)
                    runOnUiThread {
                        webView.evaluateJavascript("window.onBackupSaved();", null)
                    }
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
