package com.sojupapa.photoorganizer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val thumbs = ConcurrentHashMap<Long, Uri>()
    private val pool = Executors.newFixedThreadPool(4)
    @Volatile private var loading = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    // 아래 세 값은 UI 스레드에서만 접근한다.
    private var dialog: AlertDialog? = null
    private var pickerOpening = false
    private var pickAfterGrant = false
    private var immersive = false
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var pendingCard: PendingCard? = null
    // 카드 저장은 한 번에 하나씩 처리한다. 사진 스캔(pool)과 섞이지 않는다.
    private val cardWorker = Executors.newSingleThreadExecutor()
    // cardWorker에서만 접근한다. 같은 카드를 저장 후 공유할 때 두 번 저장하지 않는다.
    private var lastCard: Pair<Int, Uri>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.allowFileAccess = true
        web.settings.allowContentAccess = true
        web.addJavascriptInterface(Bridge(), "AndroidBridge")
        web.webChromeClient = object : WebChromeClient() {
            // 웹의 requestFullscreen()이 WebView에서 동작하려면 필요하다.
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                view.setBackgroundColor(Color.BLACK)
                (window.decorView as ViewGroup).addView(
                    view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                setStageImmersive(true)
            }

            override fun onHideCustomView() {
                val view = customView ?: return
                customView = null
                (window.decorView as ViewGroup).removeView(view)
                setStageImmersive(false)
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
            }

            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val accept = toMimeTypes(params.acceptTypes)
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (accept.size == 1) accept[0] else "*/*"
                    if (accept.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, accept.toTypedArray())
                    // 폴더 선택 모드(webkitdirectory)에서도 여러 파일을 고를 수 있게 한다.
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode != FileChooserParams.MODE_OPEN)
                }
                return try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, 2001)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    toastJs("파일 선택 화면을 열 수 없어요.")
                    false
                }
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                // 음악 출처·라이선스 링크는 앱 화면을 덮지 않고 브라우저로 연다.
                if (!req.isForMainFrame) return false // 유튜브 플레이어(iframe) 안의 이동은 그대로 둔다
                val scheme = req.url.scheme
                if (scheme != "https" && scheme != "http") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, req.url)) } catch (e: Exception) { }
                return true
            }

            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val url = req.url.toString()
                if (url == PAGE_URL) return WebResourceResponse("text/html", "utf-8", assets.open("index.html"))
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
                        // 페이지와 출처가 같아 CORS 헤더 없이 요약 카드를 뽑을 수 있다.
                        // 헤더를 "*"로 열면 외부 iframe(유튜브)이 사진 썸네일을 읽을 수 있으므로 붙이지 않는다.
                        WebResourceResponse("image/jpeg", null, ByteArrayInputStream(out.toByteArray()))
                    } catch (e: Exception) { null }
                }
                return null
            }
        }
        web.loadUrl(PAGE_URL)
        requestPerms()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 2001) return
        val cb = fileCallback ?: return
        fileCallback = null
        if (resultCode != RESULT_OK || data == null) {
            cb.onReceiveValue(null)
            return
        }
        val uris = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris += it }
        } else {
            data.data?.let { uris += it }
        }
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    /** 웹 accept 값(".zip" 같은 확장자 포함)을 Intent가 이해하는 MIME 타입으로 바꾼다. */
    private fun toMimeTypes(accept: Array<String>?): List<String> {
        val tokens = accept.orEmpty()
            .flatMap { it.split(',') }
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
        val mimes = tokens.mapNotNull { token ->
            if (token.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(token.drop(1))
            else token.takeIf { it.contains('/') }
        }.distinct()
        return if ("*/*" in mimes) emptyList() else mimes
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
        if (code == 1002) {
            val card = pendingCard ?: return
            pendingCard = null
            if (canWriteLegacy()) cardWorker.execute { storeCard(card) }
            else Toast.makeText(this, "저장 권한을 허용해야 요약 카드를 저장할 수 있어요.", Toast.LENGTH_LONG).show()
            return
        }
        if (code != 1001) return
        val resume = pickAfterGrant
        pickAfterGrant = false
        // 요청이 중단되면 결과 배열이 비어 올 수 있으므로 실제 권한 상태로 판단한다.
        val denied = neededPerms()
        if (denied.isEmpty()) {
            if (resume) showAlbumPicker()
            return
        }
        if (resume && perms.isNotEmpty() && denied.none { shouldShowRequestPermissionRationale(it) }) {
            // 시스템이 더 이상 권한 창을 띄우지 않는 상태로 보고 앱 설정으로 안내한다.
            showDialog(
                AlertDialog.Builder(this)
                    .setTitle("권한이 필요해요")
                    .setMessage("사진·위치 권한이 꺼져 있어요. 앱 설정 > 권한에서 사진 권한을 허용해주세요.")
                    .setPositiveButton("설정 열기") { _, _ -> openAppSettings() }
                    .setNegativeButton("취소", null)
            )
        } else {
            Toast.makeText(this, "사진·위치 권한을 허용해야 위치를 읽을 수 있어요. 불러오기 버튼을 누르면 다시 요청해요.", Toast.LENGTH_LONG).show()
        }
    }

    private fun openAppSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        } catch (e: Exception) {
            toastJs("설정 > 앱 > 포토 오가나이저 > 권한에서 켜주세요.")
        }
    }

    /** 종료 중인 Activity에는 창을 띄우지 않고, 이전 창은 닫는다. */
    private fun showDialog(builder: AlertDialog.Builder) {
        if (isFinishing || isDestroyed) return
        dialog?.dismiss()
        dialog = builder.show()
    }

    inner class Bridge {
        @JavascriptInterface
        fun loadPhotos() {
            runOnUiThread { showAlbumPicker() }
        }

        @JavascriptInterface
        fun pickAlbum() {
            runOnUiThread { showAlbumPicker() }
        }

        @JavascriptInterface
        fun setFullscreen(on: Boolean) {
            runOnUiThread { setStageImmersive(on) }
        }

        /** PNG(base64)를 갤러리의 Pictures/포토오가나이저 에 저장한다. */
        @JavascriptInterface
        fun saveImage(base64: String, name: String) = submitCard(base64, name, false)

        /** 저장한 뒤 공유 창을 연다. */
        @JavascriptInterface
        fun shareImage(base64: String, name: String) = submitCard(base64, name, true)
    }

    // ---- 전체화면 ----

    private fun setStageImmersive(on: Boolean) {
        if (isFinishing || isDestroyed) return
        immersive = on
        applyImmersive()
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun applyImmersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(!immersive)
            val controller = window.insetsController ?: return
            if (immersive) {
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            } else {
                controller.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (immersive)
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            else View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    // 창이나 다른 앱에 다녀오면 시스템 바가 다시 나올 수 있다.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && immersive) applyImmersive()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            customView != null -> web.webChromeClient?.onHideCustomView()
            immersive -> {
                setStageImmersive(false)
                web.evaluateJavascript("window.__nativeExitFullscreen && window.__nativeExitFullscreen()", null)
            }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // ---- 요약 카드 저장·공유 ----

    private class PendingCard(val bytes: ByteArray, val name: String, val share: Boolean)

    private fun canWriteLegacy() = Build.VERSION.SDK_INT >= 29 ||
        checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun submitCard(base64: String, name: String, share: Boolean) {
        val bytes = try { Base64.decode(base64, Base64.DEFAULT) } catch (e: IllegalArgumentException) { ByteArray(0) }
        if (bytes.isEmpty()) {
            toastNative("요약 카드 이미지를 만들지 못했어요.")
            return
        }
        // 파일 이름에 경로가 섞이지 않게 한다.
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().ifBlank { "나의-발자취-요약" }
            .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" } // 확장자가 없으면 갤러리·파일 앱이 열지 못한다
        val card = PendingCard(bytes, safe, share)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (canWriteLegacy()) cardWorker.execute { storeCard(card) }
            else {
                pendingCard = card
                requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1002)
            }
        }
    }

    private fun storeCard(card: PendingCard) {
        val key = card.bytes.contentHashCode()
        try {
            val reuse = lastCard?.takeIf { card.share && it.first == key && isReadable(it.second) }?.second
            val uri = reuse ?: writeCard(card).also { lastCard = key to it }
            if (card.share) runOnUiThread { openShare(uri) }
            else toastNative("요약 카드를 저장했어요. 갤러리 > $CARD_ALBUM")
        } catch (e: Exception) {
            toastNative("요약 카드를 저장하지 못했어요: ${e.message}")
        }
    }

    private fun isReadable(uri: Uri): Boolean = try {
        contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (e: Exception) { false }

    private fun writeCard(card: PendingCard): Uri {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, card.name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        }
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + CARD_ALBUM)
            values.put(MediaStore.Images.Media.IS_PENDING, 1)
            // 같은 이름은 시스템이 (1), (2)…를 붙이지만 한도를 넘으면 실패하므로 시각을 붙여 다시 시도한다.
            val uri = try { contentResolver.insert(images, values) } catch (e: Exception) { null } ?: run {
                values.put(MediaStore.Images.Media.DISPLAY_NAME, stampedName(card.name))
                contentResolver.insert(images, values)
            } ?: throw IllegalStateException("저장 공간을 열 수 없어요")
            try {
                (contentResolver.openOutputStream(uri) ?: throw IllegalStateException("파일을 쓸 수 없어요"))
                    .use { it.write(card.bytes) }
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null) // 쓰다 만 빈 항목을 남기지 않는다
                throw e
            }
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), CARD_ALBUM)
        if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("폴더를 만들 수 없어요")
        // 이름이 늘 같으므로 먼저 저장한 카드를 덮어쓰지 않게 한다.
        val file = File(dir, card.name).let { if (it.exists()) File(dir, stampedName(card.name)) else it }
        file.writeBytes(card.bytes)
        values.put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
        @Suppress("DEPRECATION")
        values.put(MediaStore.Images.Media.DATA, file.absolutePath)
        val uri = contentResolver.insert(images, values) ?: throw IllegalStateException("갤러리에 등록하지 못했어요")
        MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf("image/png"), null)
        return uri
    }

    private fun stampedName(name: String) =
        name.dropLast(4) + "-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(System.currentTimeMillis()) + ".png"

    private fun openShare(uri: Uri) {
        if (isFinishing || isDestroyed) return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivity(Intent.createChooser(send, "요약 카드 공유")) }
        catch (e: Exception) { toastNative("공유할 앱을 열 수 없어요.") }
    }

    private fun toastNative(msg: String) {
        runOnUiThread { if (!isDestroyed) Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
    }

    private fun showAlbumPicker() {
        if (isFinishing || isDestroyed) return
        val need = neededPerms()
        if (need.isNotEmpty()) {
            pickAfterGrant = true
            requestPermissions(need, 1001)
            return
        }
        if (loading) {
            toastJs("사진을 읽는 중이에요. 잠시만 기다려주세요.")
            return
        }
        // 버튼 연타로 앨범 창이 겹쳐 뜨는 것을 막는다.
        if (pickerOpening || dialog?.isShowing == true) return
        pickerOpening = true
        pool.execute {
            val albums = queryAlbums()
            runOnUiThread {
                pickerOpening = false
                if (albums.isEmpty()) {
                    toastJs("사진을 찾지 못했어요. 권한을 확인해주세요.")
                    return@runOnUiThread
                }
                val total = albums.sumOf { it.count }
                val labels = mutableListOf("전체 사진 (${total}장)")
                albums.forEach { labels += "${it.name} (${it.count}장)" }
                showDialog(
                    AlertDialog.Builder(this)
                        .setTitle("앨범·폴더 선택")
                        .setItems(labels.toTypedArray()) { _, which ->
                            val bucket = if (which == 0) null else albums[which - 1]
                            showPeriodPicker(bucket)
                        }
                        .setNegativeButton("취소", null)
                )
            }
        }
    }

    private fun showPeriodPicker(bucket: Album?) {
        val now = System.currentTimeMillis()
        val yearStart = Calendar.getInstance().apply {
            set(Calendar.MONTH, 0); set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val options = listOf(
            "전체 기간" to 0L,
            "올해" to yearStart,
            "최근 1년" to now - 365L * 24 * 3600 * 1000,
            "최근 3개월" to now - 90L * 24 * 3600 * 1000
        )
        showDialog(
            AlertDialog.Builder(this)
                .setTitle((bucket?.name ?: "전체 사진") + " · 기간 선택")
                .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                    if (loading) return@setItems
                    loading = true
                    val since = options[which].second
                    pool.execute { scanPhotos(bucket?.id, since) }
                }
                .setNegativeButton("취소", null)
        )
    }

    private data class Album(val id: String, val name: String, val count: Int)

    private fun queryAlbums(): List<Album> {
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        val projection = arrayOf(
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        try {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null, null
            )?.use { c ->
                val idI = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
                val nameI = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                while (c.moveToNext()) {
                    val id = c.getString(idI) ?: continue
                    val name = c.getString(nameI)?.takeIf { it.isNotBlank() } ?: "기타"
                    val prev = counts[id]
                    counts[id] = name to ((prev?.second ?: 0) + 1)
                }
            }
        } catch (e: Exception) { }
        return counts.entries
            .map { Album(it.key, it.value.first, it.value.second) }
            .sortedByDescending { it.count }
    }

    private fun toastJs(msg: String) {
        if (isDestroyed) return
        web.evaluateJavascript("window.__nativeToast && window.__nativeToast(${JSONObject.quote(msg)})", null)
    }

    private fun progressJs(done: Int, total: Int, gps: Int) {
        runOnUiThread {
            if (!isDestroyed) {
                web.evaluateJavascript("window.__nativeProgress && window.__nativeProgress($done,$total,$gps)", null)
            }
        }
    }

    private fun scanPhotos(bucketId: String?, sinceMs: Long) {
        try {
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_MODIFIED
            )
            val selParts = mutableListOf<String>()
            val selArgs = mutableListOf<String>()
            if (bucketId != null) {
                selParts += MediaStore.Images.Media.BUCKET_ID + "=?"
                selArgs += bucketId
            }
            if (bucketId == null) {
                // 이 앱이 저장한 요약 카드는 여행 사진이 아니므로 뺀다.
                val bucketName = MediaStore.Images.Media.BUCKET_DISPLAY_NAME
                selParts += "($bucketName IS NULL OR $bucketName<>?)"
                selArgs += CARD_ALBUM
            }
            if (sinceMs > 0) {
                // DATE_TAKEN이 없는(NULL/0) 사진도 일단 포함하고, EXIF를 읽은 뒤 기간을 판정한다.
                val col = MediaStore.Images.Media.DATE_TAKEN
                selParts += "($col>=? OR $col IS NULL OR $col<=0)"
                selArgs += sinceMs.toString()
            }
            val items = mutableListOf<Triple<Long, String, Long>>()
            val taken = HashMap<Long, Long>()
            val modified = HashMap<Long, Long>()
            contentResolver.query(
                collection, projection,
                if (selParts.isEmpty()) null else selParts.joinToString(" AND "),
                if (selArgs.isEmpty()) null else selArgs.toTypedArray(),
                MediaStore.Images.Media.DATE_TAKEN + " ASC"
            )?.use { c ->
                val idI = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameI = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeI = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val takenI = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val modI = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                while (c.moveToNext()) {
                    val id = c.getLong(idI)
                    items += Triple(id, c.getString(nameI) ?: "photo-$id.jpg", c.getLong(sizeI))
                    taken[id] = c.getLong(takenI)
                    modified[id] = c.getLong(modI) * 1000 // DATE_MODIFIED는 초 단위
                }
            }
            val total = items.size
            if (total == 0) {
                runOnUiThread { toastJs("선택한 앨범·기간에 사진이 없어요. 다른 앨범을 골라주세요.") }
                return
            }
            val results = JSONArray()
            var done = 0
            var gps = 0
            val lock = Any()
            val latch = java.util.concurrent.CountDownLatch(items.size)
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
                        val takenMs: Long? = taken[id]?.takeIf { it > 0 }
                        var dateMs: Long? = takenMs
                        var model: String? = null
                        try {
                            contentResolver.openInputStream(uri)?.use { input ->
                                val exif = ExifInterface(input)
                                exif.latLong?.let { lat = it[0]; lng = it[1] }
                                val dt = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                                if (dt != null) {
                                    // SimpleDateFormat은 스레드 안전하지 않으므로 작업마다 새로 만든다.
                                    // "0000:00:00 00:00:00" 같은 빈 날짜는 음수가 되므로 버린다.
                                    try {
                                        val parsed = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(dt)?.time
                                        if (parsed != null && parsed > 0) dateMs = parsed
                                    } catch (e: Exception) { }
                                }
                                model = exif.getAttribute(ExifInterface.TAG_MODEL)
                            }
                        } catch (e: Exception) { }
                        // DATE_TAKEN이 있으면 쿼리에서 이미 걸러졌다. 없으면 EXIF → 수정일 순으로 판정한다.
                        val inPeriod = sinceMs <= 0 || takenMs != null ||
                            (dateMs ?: modified[id] ?: 0L) >= sinceMs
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
                            done++
                            if (inPeriod) {
                                results.put(obj)
                                if (obj.has("lat")) gps++
                            }
                            if (done % 25 == 0 || done == total) progressJs(done, total, gps)
                        }
                    } finally { latch.countDown() }
                }
            }
            latch.await()
            if (results.length() == 0) {
                runOnUiThread { toastJs("선택한 앨범·기간에 사진이 없어요. 다른 앨범을 골라주세요.") }
                return
            }
            val payload = results.toString()
            runOnUiThread {
                if (!isDestroyed) {
                    web.evaluateJavascript(
                        "window.__nativeLoad && window.__nativeLoad(${JSONObject.quote(payload)})", null)
                }
            }
        } catch (e: Exception) {
            runOnUiThread { toastJs("사진 읽는 중 오류: ${e.message}") }
        } finally {
            loading = false
        }
    }

    // 앱이 뒤로 가면 쇼와 배경음악을 멈춘다 (WebView가 visibilitychange를 보낸다).
    override fun onPause() {
        web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onDestroy() {
        pool.shutdownNow()
        cardWorker.shutdown() // 저장 중인 카드는 끝까지 쓴다
        dialog?.dismiss()
        dialog = null
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        // WebView를 정리하지 않으면 Activity가 누수되고 배경음악이 계속 재생될 수 있다.
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    private companion object {
        const val CARD_ALBUM = "포토오가나이저"
        // 앱에 든 index.html을 https 주소로 연다(shouldInterceptRequest가 응답하며 네트워크로 나가지 않는다).
        // file://로 열면 Referer가 없어 유튜브 플레이어가 재생을 거부한다(오류 153).
        const val PAGE_URL = "https://appassets.androidplatform.net/index.html"
    }
}
