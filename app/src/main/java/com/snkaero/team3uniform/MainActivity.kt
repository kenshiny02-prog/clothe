package com.snkaero.team3uniform

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val splashFileName = "splash_custom.jpg"

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleImportedFile(uri)
        }
    }

    private val splashImageLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleSplashImage(uri)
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

    private fun handleSplashImage(uri: Uri) {
        try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }

            val maxDim = 1440
            var sampleSize = 1
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW > maxDim || srcH > maxDim) {
                var halfW = srcW / 2
                var halfH = srcH / 2
                while ((halfW / sampleSize) >= maxDim || (halfH / sampleSize) >= maxDim) {
                    sampleSize *= 2
                }
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
            if (decoded == null) {
                Toast.makeText(this, "이미지를 불러오지 못했습니다.", Toast.LENGTH_SHORT).show()
                return
            }

            val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
                val ratio = minOf(maxDim.toFloat() / decoded.width, maxDim.toFloat() / decoded.height)
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                val resized = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                if (resized != decoded) decoded.recycle()
                resized
            } else {
                decoded
            }

            val outBytes = ByteArrayOutputStream().use { baos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                baos.toByteArray()
            }
            scaled.recycle()

            val targetFile = File(filesDir, splashFileName)
            FileOutputStream(targetFile).use { fos -> fos.write(outBytes) }

            val b64 = Base64.encodeToString(outBytes, Base64.NO_WRAP)
            val dataUrl = "data:image/jpeg;base64,$b64"
            val quoted = JSONObject.quote(dataUrl)

            runOnUiThread {
                webView.evaluateJavascript("window.onSplashImageSelected($quoted);", null)
                Toast.makeText(this, "시작화면 이미지가 저장되었습니다.", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "이미지 저장 오류: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun readAssetBytesOrNull(name: String): ByteArray? {
        return try {
            assets.open(name).use { it.readBytes() }
        } catch (_: Exception) {
            null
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
        fun openSplashImagePicker() {
            runOnUiThread {
                splashImageLauncher.launch(arrayOf("image/*"))
            }
        }

        @JavascriptInterface
        fun getSplashImageDataUrl(): String {
            return try {
                val customFile = File(filesDir, splashFileName)
                if (customFile.exists() && customFile.length() > 0L) {
                    val bytes = customFile.readBytes()
                    "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                } else {
                    val candidates = listOf(
                        "splash.jpg" to "image/jpeg",
                        "splash.jpeg" to "image/jpeg",
                        "splash.png" to "image/png",
                        "splash.webp" to "image/webp"
                    )
                    var found = ""
                    for ((assetName, mime) in candidates) {
                        val bytes = readAssetBytesOrNull(assetName)
                        if (bytes != null && bytes.isNotEmpty()) {
                            found = "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                            break
                        }
                    }
                    found
                }
            } catch (_: Exception) {
                ""
            }
        }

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
            attachXlsx: Boolean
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
