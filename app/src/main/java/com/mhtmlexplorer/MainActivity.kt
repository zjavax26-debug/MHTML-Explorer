package com.mhtmlexplorer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_OPEN = 1001
        private const val REQUEST_SAVE_RESOURCE = 1002
        private const val REQUEST_EXPORT_ALL = 1003
        private const val MAX_ARCHIVE_SIZE = 64L * 1024L * 1024L

        private const val COLOR_BACKGROUND = 0xFF171A20.toInt()
        private const val COLOR_SURFACE = 0xFF232832.toInt()
        private const val COLOR_CARD = 0xFF292F3A.toInt()
        private const val COLOR_ACCENT = 0xFF35B8C8.toInt()
        private const val COLOR_TEXT = 0xFFF3F5F7.toInt()
        private const val COLOR_MUTED = 0xFF9AA4B2.toInt()
    }

    private val worker = Executors.newSingleThreadExecutor()

    private lateinit var openButton: TextView
    private lateinit var statusLabel: TextView
    private lateinit var pageArea: FrameLayout
    private lateinit var pagePlaceholder: TextView
    private lateinit var webView: WebView
    private lateinit var imagesScroll: ScrollView
    private lateinit var imagesGrid: GridLayout
    private lateinit var filesScroll: ScrollView
    private lateinit var filesContent: LinearLayout
    private lateinit var pageTab: TextView
    private lateinit var imagesTab: TextView
    private lateinit var filesTab: TextView

    private var currentResources: List<ArchiveResource> = emptyList()
    private var pendingSaveResource: ArchiveResource? = null
    private var currentTab = "page"
    private var currentPageTitle = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildLayout()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            handleIncomingIntent(intent)
        }
    }

    private fun buildLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BACKGROUND)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
        }

        val titleGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val title = TextView(this).apply {
            text = "MHTML Explorer"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT)
        }

        val subtitle = TextView(this).apply {
            text = "Browse saved web pages"
            textSize = 12f
            setTextColor(COLOR_MUTED)
            setPadding(0, dp(3), 0, 0)
        }

        titleGroup.addView(title)
        titleGroup.addView(subtitle)
        header.addView(
            titleGroup,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        openButton = makeButton("OPEN FILE", true).apply {
            setOnClickListener { openMhtmlPicker() }
        }
        header.addView(
            openButton,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44))
        )
        root.addView(header)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(4), dp(14), dp(10))
        }

        pageTab = makeTab("Page")
        imagesTab = makeTab("Images")
        filesTab = makeTab("Files")

        tabs.addView(pageTab, LinearLayout.LayoutParams(0, dp(44), 1f))
        tabs.addView(imagesTab, LinearLayout.LayoutParams(0, dp(44), 1f))
        tabs.addView(filesTab, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(tabs)

        val contentFrame = FrameLayout(this)

        pageArea = FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            visibility = View.GONE
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.safeBrowsingEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val target = request?.url ?: return true
                    return target.scheme != "file"
                }

                @Suppress("DEPRECATION")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    return !url.orEmpty().startsWith("file:", ignoreCase = true)
                }
            }
        }

        pagePlaceholder = TextView(this).apply {
            text = "Open an MHTML file to preview its saved page."
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(COLOR_MUTED)
            setPadding(dp(28), dp(20), dp(28), dp(20))
        }

        pageArea.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        pageArea.addView(
            pagePlaceholder,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        imagesScroll = ScrollView(this).apply {
            visibility = View.GONE
            setFillViewport(true)
        }
        imagesGrid = GridLayout(this).apply {
            columnCount = 2
            setPadding(dp(8), dp(8), dp(8), dp(16))
        }
        imagesScroll.addView(
            imagesGrid,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        filesScroll = ScrollView(this).apply {
            visibility = View.GONE
            setFillViewport(true)
        }
        filesContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(20))
        }
        filesScroll.addView(
            filesContent,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        contentFrame.addView(
            pageArea,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        contentFrame.addView(
            imagesScroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        contentFrame.addView(
            filesScroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.addView(
            contentFrame,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        statusLabel = TextView(this).apply {
            text = "No file opened"
            textSize = 11f
            setTextColor(COLOR_MUTED)
            setPadding(dp(18), dp(9), dp(18), dp(10))
            setBackgroundColor(COLOR_SURFACE)
        }
        root.addView(statusLabel)

        setContentView(root)
        selectTab("page")
        renderImages()
        renderFiles()
    }

    private fun makeTab(label: String): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener {
                when (this) {
                    pageTab -> selectTab("page")
                    imagesTab -> selectTab("images")
                    filesTab -> selectTab("files")
                }
            }
        }
    }

    private fun makeButton(label: String, filled: Boolean): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isAllCaps = false
            setTextColor(if (filled) Color.WHITE else COLOR_ACCENT)
            background = roundedBackground(
                if (filled) COLOR_ACCENT else COLOR_CARD,
                dp(12)
            )
            setPadding(dp(14), dp(8), dp(14), dp(8))
            minimumWidth = dp(72)
        }
    }

    private fun roundedBackground(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    private fun selectTab(tab: String) {
        currentTab = tab
        pageArea.visibility = if (tab == "page") View.VISIBLE else View.GONE
        imagesScroll.visibility = if (tab == "images") View.VISIBLE else View.GONE
        filesScroll.visibility = if (tab == "files") View.VISIBLE else View.GONE

        listOf(
            Pair(pageTab, "page"),
            Pair(imagesTab, "images"),
            Pair(filesTab, "files")
        ).forEach { item ->
            val selected = item.second == tab
            item.first.background = roundedBackground(
                if (selected) COLOR_ACCENT else COLOR_SURFACE,
                dp(12)
            )
            item.first.setTextColor(if (selected) Color.WHITE else COLOR_MUTED)
        }
    }

    private fun openMhtmlPicker() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "application/x-mimearchive",
                    "message/rfc822",
                    "text/html",
                    "application/octet-stream"
                )
            )
        }
        startActivityForResult(picker, REQUEST_OPEN)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return

        val uri = if (incoming.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            incoming.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        } else {
            incoming.data
        }

        if ((incoming.action == Intent.ACTION_VIEW || incoming.action == Intent.ACTION_SEND) &&
            uri != null
        ) {
            loadArchive(uri)
        }
    }

    private fun loadArchive(uri: Uri) {
        openButton.isEnabled = false
        openButton.alpha = 0.55f
        statusLabel.text = "Reading MHTML archive..."

        worker.execute {
            try {
                val bytes = readUri(uri)
                val parsed = MhtmlArchiveParser.parse(bytes)
                val prepared = MhtmlRenderer.prepare(parsed, cacheDir)

                runOnUiThread {
                    currentResources = prepared.resources
                    currentPageTitle = prepared.title
                    webView.loadDataWithBaseURL(
                        prepared.cacheDirectory.toURI().toString(),
                        prepared.html,
                        "text/html",
                        "UTF-8",
                        null
                    )
                    webView.visibility = View.VISIBLE
                    pagePlaceholder.visibility = View.GONE
                    updateTabLabels()
                    renderImages()
                    renderFiles()
                    selectTab("page")
                    statusLabel.text = prepared.title + "  •  " +
                        prepared.resources.count { it.isImage } + " images  •  " +
                        prepared.resources.size + " files"
                    openButton.isEnabled = true
                    openButton.alpha = 1f
                }
            } catch (exception: Exception) {
                runOnUiThread {
                    openButton.isEnabled = true
                    openButton.alpha = 1f
                    statusLabel.text = "Could not open this archive"
                    showError(exception.message ?: "The selected file could not be read.")
                }
            }
        }
    }

    private fun readUri(uri: Uri): ByteArray {
        val input = contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Android could not open the selected file.")

        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L

            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count.toLong()
                if (total > MAX_ARCHIVE_SIZE) {
                    throw IllegalArgumentException("The archive is larger than the 64 MB limit.")
                }
                output.write(buffer, 0, count)
            }

            return output.toByteArray()
        }
    }

    private fun updateTabLabels() {
        val imageCount = currentResources.count { it.isImage }
        pageTab.text = "Page"
        imagesTab.text = "Images (" + imageCount + ")"
        filesTab.text = "Files (" + currentResources.size + ")"
    }

    private fun renderImages() {
        imagesGrid.removeAllViews()
        val images = currentResources.filter { it.isImage }

        if (images.isEmpty()) {
            val empty = emptyMessage("No embedded images were found.")
            imagesGrid.addView(
                empty,
                GridLayout.LayoutParams().apply {
                    width = GridLayout.LayoutParams.MATCH_PARENT
                    height = GridLayout.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(0, 2)
                }
            )
            return
        }

        images.forEach { resource ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = roundedBackground(COLOR_CARD, dp(12))
                isClickable = true
                isFocusable = true
                setOnClickListener { showImagePreview(resource) }
            }

            val preview = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(COLOR_SURFACE)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(124)
                )
            }

            val file = resource.cachedFile
            val bitmap = if (file != null && file.exists()) {
                decodeSampledBitmap(file, 480, 360)
            } else {
                null
            }
            if (bitmap != null) {
                preview.setImageBitmap(bitmap)
            } else {
                preview.setImageResource(android.R.drawable.ic_menu_report_image)
                preview.scaleType = ImageView.ScaleType.CENTER_INSIDE
            }

            val name = TextView(this).apply {
                text = resource.fileName
                textSize = 12f
                maxLines = 2
                setTextColor(COLOR_TEXT)
                setPadding(dp(3), dp(8), dp(3), dp(2))
            }

            card.addView(preview)
            card.addView(name)

            imagesGrid.addView(
                card,
                GridLayout.LayoutParams().apply {
                    width = 0
                    height = GridLayout.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(6), dp(6), dp(6), dp(6))
                }
            )
        }
    }

    private fun showImagePreview(resource: ArchiveResource) {
        val file = resource.cachedFile ?: return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            val bitmap = decodeSampledBitmap(file, 1600, 1800)
            if (bitmap != null) {
                setImageBitmap(bitmap)
            } else {
                setImageResource(android.R.drawable.ic_menu_report_image)
            }
        }

        container.addView(
            image,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(360)
            )
        )

        val details = TextView(this).apply {
            text = resource.mimeType + "  •  " + formatSize(resource.data.size.toLong())
            textSize = 12f
            setTextColor(COLOR_MUTED)
            setPadding(dp(4), dp(10), dp(4), dp(4))
        }
        container.addView(details)

        AlertDialog.Builder(this)
            .setTitle(resource.fileName)
            .setView(container)
            .setNegativeButton("Close", null)
            .setPositiveButton("Save image") { _, _ -> saveResource(resource) }
            .show()
    }

    private fun renderFiles() {
        filesContent.removeAllViews()

        if (currentResources.isEmpty()) {
            filesContent.addView(emptyMessage("No embedded files were found."))
            return
        }

        val exportButton = makeButton("EXPORT ALL FILES", true).apply {
            setOnClickListener { exportAllFiles() }
        }
        filesContent.addView(
            exportButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply {
                bottomMargin = dp(12)
            }
        )

        currentResources.forEach { resource ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBackground(COLOR_CARD, dp(12))
                setPadding(dp(12), dp(9), dp(10), dp(9))
            }

            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            val name = TextView(this).apply {
                text = resource.fileName
                textSize = 13f
                maxLines = 2
                setTextColor(COLOR_TEXT)
                typeface = Typeface.DEFAULT_BOLD
            }

            val info = TextView(this).apply {
                text = resource.mimeType + "  •  " + formatSize(resource.data.size.toLong())
                textSize = 10f
                setTextColor(COLOR_MUTED)
                setPadding(0, dp(4), 0, 0)
            }

            labels.addView(name)
            labels.addView(info)
            row.addView(
                labels,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            val saveButton = makeButton("SAVE", false).apply {
                setOnClickListener { saveResource(resource) }
            }
            row.addView(
                saveButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(40)
                ).apply {
                    leftMargin = dp(8)
                }
            )

            filesContent.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(8)
                }
            )
        }
    }

    private fun emptyMessage(message: String): TextView {
        return TextView(this).apply {
            text = message
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(COLOR_MUTED)
            setPadding(dp(22), dp(30), dp(22), dp(30))
        }
    }

    private fun saveResource(resource: ArchiveResource) {
        pendingSaveResource = resource
        val saveIntent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = resource.mimeType.ifBlank { "application/octet-stream" }
            putExtra(Intent.EXTRA_TITLE, resource.fileName)
        }
        startActivityForResult(saveIntent, REQUEST_SAVE_RESOURCE)
    }

    private fun exportAllFiles() {
        if (currentResources.isEmpty()) {
            Toast.makeText(this, "There are no files to export.", Toast.LENGTH_SHORT).show()
            return
        }

        val folderIntent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        startActivityForResult(folderIntent, REQUEST_EXPORT_ALL)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (resultCode != RESULT_OK || data?.data == null) {
            pendingSaveResource = null
            return
        }

        val uri = data.data!!

        when (requestCode) {
            REQUEST_OPEN -> loadArchive(uri)

            REQUEST_SAVE_RESOURCE -> {
                val resource = pendingSaveResource
                pendingSaveResource = null
                if (resource != null) {
                    worker.execute {
                        try {
                            contentResolver.openOutputStream(uri, "w")?.use { output ->
                                output.write(resource.data)
                            } ?: throw IllegalStateException("The destination could not be opened.")

                            runOnUiThread {
                                Toast.makeText(
                                    this,
                                    "File saved successfully.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } catch (exception: Exception) {
                            runOnUiThread {
                                showError(exception.message ?: "The file could not be saved.")
                            }
                        }
                    }
                }
            }

            REQUEST_EXPORT_ALL -> exportResourcesToFolder(uri)
        }
    }

    private fun exportResourcesToFolder(treeUri: Uri) {
        val resources = currentResources.toList()
        worker.execute {
            var exported = 0
            val errors = mutableListOf<String>()

            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    contentResolver.takePersistableUriPermission(treeUri, flags)
                } catch (_: Exception) {
                    // Some document providers grant temporary access only.
                }

                val treeId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeId)

                resources.forEach { resource ->
                    try {
                        val childUri = DocumentsContract.createDocument(
                            contentResolver,
                            parentUri,
                            resource.mimeType.ifBlank { "application/octet-stream" },
                            resource.fileName
                        ) ?: throw IllegalStateException("The destination rejected this file.")

                        contentResolver.openOutputStream(childUri, "w")?.use { output ->
                            output.write(resource.data)
                        } ?: throw IllegalStateException("The destination could not be opened.")

                        exported += 1
                    } catch (exception: Exception) {
                        errors.add(resource.fileName)
                    }
                }
            } catch (exception: Exception) {
                runOnUiThread {
                    showError(exception.message ?: "The destination folder could not be accessed.")
                }
                return@execute
            }

            runOnUiThread {
                val message = if (errors.isEmpty()) {
                    "Exported " + exported + " files."
                } else {
                    "Exported " + exported + " of " + resources.size +
                        " files. " + errors.size + " could not be saved."
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun decodeSampledBitmap(file: File, requestedWidth: Int, requestedHeight: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, bounds)

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null
            }

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > requestedWidth * 2 ||
                bounds.outHeight / sampleSize > requestedHeight * 2
            ) {
                sampleSize *= 2
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, options)
        } catch (_: Exception) {
            null
        }
    }

    private fun formatSize(size: Long): String {
        return when {
            size < 1024L -> size.toString() + " B"
            size < 1024L * 1024L ->
                String.format(Locale.US, "%.1f KB", size / 1024.0)
            else ->
                String.format(Locale.US, "%.2f MB", size / (1024.0 * 1024.0))
        }
    }

    private fun displayName(uri: Uri): String {
        return try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            } ?: uri.lastPathSegment ?: "MHTML archive"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "MHTML archive"
        }
    }

    private fun showError(message: String) {
        AlertDialog.Builder(this)
            .setTitle("Unable to complete action")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    override fun onDestroy() {
        webView.destroy()
        worker.shutdownNow()
        super.onDestroy()
    }
}
