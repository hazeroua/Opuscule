package fr.opuscule.android.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.View
import androidx.annotation.RequiresApi
import fr.opuscule.android.data.NotebookWidth
import fr.opuscule.android.data.objects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.roundToInt

/** A sheet is as wide as an A4 page. */
private const val PointsPerUnit = 595f / NotebookWidth

/** Text is laid out larger than the sheet: line positions are whole pixels. */
internal const val TextDetail = 4

/** The editor itself lays the text out, so it breaks exactly like on the sheet. */
internal fun notebookTextLayout(context: Context, html: String, width: Float, minHeight: Float = 0f) = NotebookTextEditor(context).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_PX, NotebookTextSize.toFloat() * TextDetail)
    load(html)
    this.minHeight = (minHeight * TextDetail).roundToInt()
    measure(View.MeasureSpec.makeMeasureSpec((width * TextDetail).roundToInt(), View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    layout(0, 0, measuredWidth, measuredHeight)
}

/** One page, ready to be drawn in sheet units. Main thread only, like the views it uses. */
internal class NotebookPageDrawing(context: Context, private val page: JSONObject, private val paper: JSONObject, private val photos: Map<String, Bitmap>) {
    private val zones = page.optJSONArray("textBoxes")?.objects().orEmpty().map { zone ->
        zone to notebookTextLayout(context, zone.optString("html"), zone.optDouble("width", 360.0).toFloat().coerceAtLeast(NotebookZoneMinWidth),
            zone.optDouble("height", NotebookZoneMinHeight.toDouble()).toFloat())
    }
    val width = notebookPageWidth(page)
    val height = maxOf(notebookPageHeight(page), zones.maxOfOrNull { (zone, text) -> zone.optDouble("y", 0.0).toFloat() + text.height / TextDetail + 60f } ?: 0f)

    fun draw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(0f, 0f, width, height)
        canvas.drawRect(0f, 0f, width, height, Paint().apply { color = inkColor(paper.optString("color", "#ffffff")) })
        drawPattern(canvas)
        drawPhotos(canvas, below = true)
        zones.forEach { (zone, text) ->
            canvas.save()
            canvas.translate(zone.optDouble("x", 0.0).toFloat(), zone.optDouble("y", 0.0).toFloat())
            canvas.scale(1f / TextDetail, 1f / TextDetail)
            text.draw(canvas)
            canvas.restore()
        }
        drawPhotos(canvas, below = false)
        page.getJSONArray("strokes").objects().forEach { inkShape(it).draw(canvas) }
        canvas.restore()
    }

    private fun drawPattern(canvas: Canvas) {
        val spacing = paper.optInt("spacing", 28)
        val stepX = paper.optInt("spacingX", spacing).coerceIn(12, 80)
        val stepY = paper.optInt("spacingY", spacing).coerceIn(12, 80)
        val columns = 0..(width / stepX).toInt()
        val rows = 0..(height / stepY).toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55818096; strokeWidth = 1f; strokeCap = Paint.Cap.ROUND }
        when (paper.optString("kind")) {
            "dots" -> {
                paint.strokeWidth = 2f
                canvas.drawPoints(rows.flatMap { row -> columns.flatMap { listOf(it * stepX.toFloat(), row * stepY.toFloat()) } }.toFloatArray(), paint)
            }
            "lined", "grid" -> {
                rows.forEach { canvas.drawLine(0f, it * stepY.toFloat(), width, it * stepY.toFloat(), paint) }
                if (paper.optString("kind") == "grid") columns.forEach { canvas.drawLine(it * stepX.toFloat(), 0f, it * stepX.toFloat(), height, paint) }
            }
        }
    }

    private fun drawPhotos(canvas: Canvas, below: Boolean) = page.getJSONArray("photos").objects()
        .filter { (it.optString("layer") == "belowText") == below }.forEach { photo ->
            val image = photos[photo.optString("id")] ?: return@forEach
            val width = photo.optDouble("width", 580.0).toFloat()
            val height = width * image.height / image.width
            val caption = photo.optString("caption")
            val total = height + if (caption.isBlank()) 0f else 26f
            canvas.save()
            canvas.translate(photo.optDouble("x", 0.0).toFloat(), photo.optDouble("y", 0.0).toFloat())
            canvas.rotate(photo.optInt("rotation").toFloat(), width / 2, total / 2)
            canvas.drawBitmap(image, null, RectF(0f, 0f, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
            if (caption.isNotBlank()) {
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff25232d.toInt(); textSize = 16f }
                canvas.drawText(TextUtils.ellipsize(caption, paint, width, TextUtils.TruncateAt.END).toString(), 0f, height + 19f, paint)
            }
            canvas.restore()
        }
}

internal fun decodeNotebookPhotos(page: JSONObject): Map<String, Bitmap> = page.getJSONArray("photos").objects().mapNotNull { photo ->
    runCatching {
        val bytes = Base64.decode(photo.optString("src").substringAfter(','), Base64.DEFAULT)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        // About 290 dpi on paper: more would only make the file heavier.
        while (options.outWidth / (options.inSampleSize.coerceAtLeast(1) * 2) > photo.optDouble("width", 580.0) * 2) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        options.inJustDecodeBounds = false
        photo.optString("id") to BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)!!
    }.getOrNull()
}.toMap()

private suspend fun writeNotebookPdf(context: Context, book: JSONObject, output: OutputStream) {
    val pdf = PdfDocument()
    try {
        book.getJSONArray("pages").objects().forEachIndexed { index, page ->
            val photos = withContext(Dispatchers.IO) { decodeNotebookPhotos(page) }
            val drawing = NotebookPageDrawing(context, page, book.getJSONObject("paper"), photos)
            // Readers refuse pages above 14400 points.
            val scale = minOf(PointsPerUnit, 14400f / drawing.height, 14400f / drawing.width)
            val sheet = pdf.startPage(PdfDocument.PageInfo.Builder(ceil(drawing.width * scale).toInt(), ceil(drawing.height * scale).toInt(), index + 1).create())
            sheet.canvas.scale(scale, scale)
            drawing.draw(sheet.canvas)
            pdf.finishPage(sheet)
            yield()
        }
        withContext(Dispatchers.IO) { pdf.writeTo(output) }
    } finally { pdf.close() }
}

internal class NotebookExport(val folder: String, val json: Uri?, val pdf: Uri?)

/** Exporting a notebook always gives both files: one to read, one to import back. */
internal suspend fun exportNotebook(context: Context, book: JSONObject, title: String): NotebookExport {
    val name = title.replace(Regex("[\\\\/:*?\"<>|]"), "-").trim().ifEmpty { "Carnet" }
    val writeJson: suspend (OutputStream) -> Unit = { output -> withContext(Dispatchers.IO) { output.write(book.toString().toByteArray()) } }
    val writePdf: suspend (OutputStream) -> Unit = { output -> writeNotebookPdf(context, book, output) }
    if (Build.VERSION.SDK_INT >= 29) return NotebookExport(
        "Téléchargements/Opuscule",
        saveDownload(context, "$name.json", "application/json", writeJson),
        saveDownload(context, "$name.pdf", "application/pdf", writePdf),
    )
    val folder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("Stockage indisponible")
    File(folder, "$name.json").outputStream().use { writeJson(it) }
    File(folder, "$name.pdf").outputStream().use { writePdf(it) }
    return NotebookExport(folder.path, null, null)
}

@RequiresApi(29)
private suspend fun saveDownload(context: Context, name: String, type: String, write: suspend (OutputStream) -> Unit): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, type)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Opuscule")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Impossible de créer $name")
    try {
        (resolver.openOutputStream(uri) ?: error("Impossible d’écrire $name")).use { write(it) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri
    } catch (failure: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw failure
    }
}

internal fun openPdf(uri: Uri): Intent =
    Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

internal fun shareExport(export: NotebookExport): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(listOfNotNull(export.pdf, export.json))),
    null,
)
