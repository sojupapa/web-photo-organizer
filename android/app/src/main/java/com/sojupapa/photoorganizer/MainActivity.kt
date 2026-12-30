package com.sojupapa.photoorganizer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val thumbs = ConcurrentHashMap<Long, Uri>()
    private val pool = Executors.newFixedThreadPool(4)
    @Volatile private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.addJavascriptInterface(Bridge(), "AndroidBridge")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val url = req.url.toString()
                if (url.startsWith("https://appassets.androidplatform.net/thumb/")) {
                    val id = url.substringAfterLast('/').toLongOrNull() ?: return null
                    val uri = thumbs[id] ?: return null
                    return try {
                        val bmp: Bitmap = if (Build.VERSION.SDK_INT >= 29)
                            contentResolver.loadThumbnail(uri, Size(900, 900), null)
                        else MediaStore.Images.Thumbnails.getThumbnail(
                            contentResolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null)
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                        WebResourceResponse("image/jpeg", null, ByteArrayInputStream(out.toByteArray()))
                    } catch (e: Exception) { null }
                }
                return null
            }
        }
        web.loadUrl("file:///android_asset/index.html")
        requestPerms()
    }

    private fun neededPerms(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.READ_MEDIA_IMAGES
        else list += Manifest.permission.READ_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= 29) list += Manifest.permission.ACCESS_MEDIA_LOCATION
        return list.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
    }

    private fun requestPerms() {
        val need = neededPerms()
        if (need.isNotEmpty()) requestPermissions(need, 1001)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == 1001) {
            val denied = perms.filterIndexed { i, _ -> results.getOrNull(i) != PackageManager.PERMISSION_GRANTED }
            if (denied.isNotEmpty()) {
                Toast.makeText(this, "사진·위치 권한을 허용해야 위치를 읽을 수 있어요. 설정 > 앱 > 포토 오가나이저 > 권한에서 켜주세요.", Toast.LENGTH_LONG).show()
            }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun loadPhotos() {
            runOnUiThread {
                val need = neededPerms()
                if (need.isNotEmpty()) {
                    requestPermissions(need, 1001)
                    toastJs("권한을 허용한 뒤 다시 눌러주세요.")
                    return@runOnUiThread
                }
                if (loading) return@runOnUiThread
                loading = true
                pool.execute { scanPhotos() }
            }
        }
    }

    private fun toastJs(msg: String) {
        web.evaluateJavascript("window.__nativeToast && window.__nativeToast(${JSONObject.quote(msg)})", null)
    }

    private fun progressJs(done: Int, total: Int, gps: Int) {
        runOnUiThread {
            web.evaluateJavascript("window.__nativeProgress && window.__nativeProgress($done,$total,$gps)", null)
        }
    }

    private fun scanPhotos() {
        try {
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.MIME_TYPE
            )
            val items = mutableListOf<Triple<Long, String, Long>>()
            val taken = HashMap<Long, Long>()
            contentResolver.query(collection, projection, null, null,
                MediaStore.Images.Media.DATE_TAKEN + " ASC")?.use { c ->
                val idI = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameI = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeI = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val takenI = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                while (c.moveToNext()) {
                    val id = c.getLong(idI)
                    items += Triple(id, c.getString(nameI) ?: "photo-$id.jpg", c.getLong(sizeI))
                    taken[id] = c.getLong(takenI)
                }
            }
            val total = items.size
            if (total == 0) {
                runOnUiThread { toastJs("사진을 찾지 못했어요. 권한을 확인해주세요.") }
                loading = false
                return
            }
            val results = JSONArray()
            var done = 0
            var gps = 0
            val lock = Any()
            val latch = java.util.concurrent.CountDownLatch(items.size)
            val fmt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
            for ((id, name, size) in items) {
                pool.execute {
                    try {
                        var uri = ContentUris.withAppendedId(collection, id)
                        if (Build.VERSION.SDK_INT >= 29) {
                            try { uri = MediaStore.setRequireOriginal(uri) } catch (e: Exception) { }
                        }
                        thumbs[id] = ContentUris.withAppendedId(collection, id)
                        var lat: Double? = null
                        var lng: Double? = null
                        var dateMs: Long? = taken[id]?.takeIf { it > 0 }
                        var model: String? = null
                        try {
                            contentResolver.openInputStream(uri)?.use { input ->
                                val exif = ExifInterface(input)
                                exif.latLong?.let { lat = it[0]; lng = it[1] }
                                val dt = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                                if (dt != null) {
                                    try { dateMs = fmt.parse(dt)?.time ?: dateMs } catch (e: Exception) { }
                                }
                                model = exif.getAttribute(ExifInterface.TAG_MODEL)
                            }
                        } catch (e: Exception) { }
                        val obj = JSONObject()
                        obj.put("id", id)
                        obj.put("name", name)
                        obj.put("size", size)
                        if (dateMs != null) obj.put("dateMs", dateMs)
                        if (lat != null && lng != null && !(lat == 0.0 && lng == 0.0)) {
                            obj.put("lat", lat); obj.put("lng", lng)
                        }
                        if (model != null) obj.put("model", model)
                        synchronized(lock) {
                            results.put(obj)
                            done++
                            if (obj.has("lat")) gps++
                            if (done % 25 == 0 || done == total) progressJs(done, total, gps)
                        }
                    } finally { latch.countDown() }
                }
            }
            latch.await()
            val payload = results.toString()
            runOnUiThread {
                web.evaluateJavascript(
                    "window.__nativeLoad && window.__nativeLoad(${JSONObject.quote(payload)})", null)
            }
        } catch (e: Exception) {
            runOnUiThread { toastJs("사진 읽는 중 오류: ${e.message}") }
        } finally {
            loading = false
        }
    }

    override fun onDestroy() {
        pool.shutdownNow()
        super.onDestroy()
    }
}
