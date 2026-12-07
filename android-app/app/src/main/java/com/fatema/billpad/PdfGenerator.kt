package com.fatema.billpad

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.provider.MediaStore
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToLong

object PdfGenerator {
    private const val PAGE_WIDTH = 612
    private const val PAGE_HEIGHT = 792
    private val amountFormat = DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale("en", "US")))
    @Volatile private var previewTemplateBitmap: Bitmap? = null
    @Volatile private var previewSignatureBitmap: Bitmap? = null

    data class SavedPdf(val fileName: String, val uri: Uri)

    fun create(context: Context, document: BillDocument, challan: Boolean = false): SavedPdf? {
        val pdf = buildDocument(context, document, challan)
        val type = if (document.documentType == "quotation") "quotation" else if (challan) "challan" else "bill"
        val fileName = "fatema-$type-${document.billNumber}.pdf"
        return try {
            save(context, pdf, fileName)?.let { SavedPdf(fileName, it) }
        } finally {
            pdf.close()
        }
    }

    class PdfPrintAdapter(
        private val context: Context,
        private val document: BillDocument,
        private val challan: Boolean
    ) : PrintDocumentAdapter() {
        private var pdf: PdfDocument? = null

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: android.os.CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: android.os.Bundle?
        ) {
            pdf?.close()
            pdf = PdfGenerator.buildDocument(context, document, challan)
            val info = PrintDocumentInfo.Builder("Fatema-${document.billNumber}.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(if (document.items.isEmpty()) 1 else (document.items.size + 25) / 26)
                .build()
            callback?.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: android.os.CancellationSignal?,
            callback: WriteResultCallback?
        ) {
            try {
                val fileDescriptor = destination ?: throw IllegalStateException("Print destination is missing.")
                FileOutputStream(fileDescriptor.fileDescriptor).use { output ->
                    pdf?.writeTo(output)
                }
                callback?.onWriteFinished(arrayOf(PageRange(0, (if (document.items.isEmpty()) 1 else (document.items.size + 25) / 26) - 1)))
            } catch (_: Exception) {
                callback?.onWriteFailed("Could not create printable PDF.")
            }
        }

        override fun onFinish() {
            pdf?.close()
            pdf = null
        }
    }

    fun buildDocument(context: Context, document: BillDocument, challan: Boolean = false): PdfDocument {
        val pdf = PdfDocument()
        val template = loadTemplate(context)
        val signature = loadSignature(context)
        try {
            val orderedItems = document.items.asReversed()
            val pages = if (orderedItems.isEmpty()) listOf(emptyList()) else orderedItems.chunked(26)
            pages.forEachIndexed { index, pageItems ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1).create()
                val page = pdf.startPage(pageInfo)
                drawPage(page.canvas, document, pageItems, index, pages.size, challan, template, signature)
                pdf.finishPage(page)
            }
        } finally {
            template.recycle()
            signature.recycle()
        }
        return pdf
    }

    fun drawPreview(
        context: Context,
        canvas: Canvas,
        document: BillDocument,
        challan: Boolean,
        width: Float,
        height: Float
    ) {
        val orderedItems = document.items.asReversed()
        val pages = if (orderedItems.isEmpty()) listOf(emptyList()) else orderedItems.chunked(26)
        val template = synchronized(this) {
            previewTemplateBitmap ?: BitmapFactory.decodeResource(
                context.resources,
                R.drawable.bill_template,
                BitmapFactory.Options().apply { inSampleSize = 4 }
            )?.also { previewTemplateBitmap = it }
        } ?: throw IllegalStateException("The bill template could not be loaded.")
        val signature = synchronized(this) {
            previewSignatureBitmap ?: BitmapFactory.decodeResource(
                context.resources,
                R.drawable.owner_signature,
                BitmapFactory.Options().apply { inSampleSize = 2 }
            )?.also { previewSignatureBitmap = it }
        } ?: throw IllegalStateException("The owner signature could not be loaded.")
        canvas.save()
        canvas.scale(width / PAGE_WIDTH, height / PAGE_HEIGHT)
        drawPage(canvas, document, pages.first(), 0, pages.size, challan, template, signature)
        canvas.restore()
    }

    private fun loadTemplate(context: Context): Bitmap =
        BitmapFactory.decodeResource(context.resources, R.drawable.bill_template)
            ?: throw IllegalStateException("The bill template could not be loaded.")

    private fun loadSignature(context: Context): Bitmap =
        BitmapFactory.decodeResource(context.resources, R.drawable.owner_signature)
            ?: throw IllegalStateException("The owner signature could not be loaded.")

    private fun save(context: Context, pdf: PdfDocument, fileName: String): Uri? {
        val directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                if (!directory.exists() && !directory.mkdirs()) return null
                put(MediaStore.MediaColumns.DATA, File(directory, fileName).absolutePath)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val uri = context.contentResolver.insert(collection, values) ?: return null
        return try {
            val output = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open the downloaded PDF.")
            output.use { pdf.writeTo(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                if (context.contentResolver.update(uri, values, null, null) == 0) {
                    throw IllegalStateException("The downloaded PDF could not be made available.")
                }
            }
            uri
        } catch (error: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun drawPage(
        canvas: Canvas,
        document: BillDocument,
        items: List<BillItem>,
        pageIndex: Int,
        pageCount: Int,
        challan: Boolean,
        template: Bitmap,
        signature: Bitmap
    ) {
        val white = Paint().apply { color = Color.WHITE }
        val templatePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(template, null, RectF(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat()), templatePaint)

        canvas.drawRect(119f, 21f, 491f, 48f, white)
        drawPaperText(canvas, "MST FATEMA SEWING CORNER", 119f, 24f, 372f, 22f, Color.rgb(7, 132, 72), true, "serif", Paint.Align.CENTER)
        canvas.drawRect(120f, 62f, 492f, 77f, white)
        canvas.drawRect(92f, 78f, 522f, 91f, white)
        drawPaperText(canvas, "New Bongo Market, Jamgora, Ashulia, Savar, Dhaka", 120f, 64f, 372f, 12f, Color.rgb(53, 101, 155), true, alignment = Paint.Align.CENTER)
        drawPaperText(canvas, "Mobile: 01336-963085, E-mail: mstfatemasewingcorner@gmail.com", 92f, 79f, 430f, 9.5f, Color.rgb(23, 23, 23), true, alignment = Paint.Align.CENTER, fitToWidth = true)

        canvas.drawRect(72f, 91f, 230f, 109f, white)
        if (document.billNumber.isNotEmpty()) {
            drawPaperText(canvas, document.billNumber, 75.8f, 95f, 150f, 12f)
        }
        if (document.documentType == "quotation" || challan) {
            canvas.drawRect(214f, 92f, 398f, 112f, white)
            drawPaperText(
                canvas,
                if (document.documentType == "quotation") "PRICE QUOTATION" else "CHALLAN",
                214f,
                96f,
                184f,
                12f,
                Color.rgb(23, 54, 93),
                true,
                alignment = Paint.Align.CENTER
            )
        }

        val datePaint = Paint().apply { color = Color.WHITE }
        val date = formatDate(document.date)
        datePaint.textSize = 10.2f
        datePaint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val dateWidth = datePaint.measureText(date)
        canvas.drawRect(488f, 96.7f, 492f + dateWidth, 108.9f, white)
        drawPaperText(canvas, date, 490f, 97.7f, dateWidth + 2f, 10.2f)
        drawPaperText(canvas, document.customerName, 83f, 123f, 510f, 12f)
        drawWrappedPaperText(canvas, customerAddress(document), 83f, 144.9f, 510f, 183f, 10f)

        items.forEachIndexed { index, item ->
            val rowTop = 186f + 18.48f * index
            val itemDescription = item.description + if (item.brandOrigin.isNotEmpty()) " - ${item.brandOrigin}" else ""
            val itemQuantity = DecimalFormat("0.##", DecimalFormatSymbols(Locale.US)).format(item.quantity)
            drawItemDescription(canvas, itemDescription, 83f, rowTop, 258f, 18.48f)
            drawPaperText(canvas, itemQuantity, 350f, rowTop + 0.5f, 16f, 11f, alignment = Paint.Align.RIGHT)
            drawPaperText(canvas, item.unit, 368.7f, rowTop + 0.5f, 50f, 12f)
            if (!challan) {
                drawPaperText(canvas, amountFormat.format(item.unitPrice), 432.7f, rowTop + 0.5f, 70f, 12f)
                drawPaperText(canvas, amountFormat.format(item.total), 510.5f, rowTop + 0.5f, 101.5f, 12f)
            }
        }

        if (pageIndex == pageCount - 1 && !challan) {
            drawPaperText(canvas, amountFormat.format(document.total), 510.1f, 667f, 101.9f, 12f)
            drawPaperText(canvas, numberToWords(document.total), 75.5f, 685f, 520f, 11f)
        }
        if (pageIndex == pageCount - 1) {
            canvas.drawBitmap(
                signature,
                null,
                RectF(462f, 704f, 518f, 738f),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
        }
    }

    private fun drawItemDescription(
        canvas: Canvas,
        value: String,
        left: Float,
        top: Float,
        maxWidth: Float,
        rowHeight: Float
    ) {
        val regularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(23, 23, 23)
            textSize = 12f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        if (regularPaint.measureText(value) <= maxWidth) {
            drawPaperText(canvas, value, left, top, maxWidth, 12f)
            return
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(23, 23, 23)
            textSize = 8.5f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val lineHeight = 8.5f
        val maxLines = (rowHeight / lineHeight).toInt().coerceAtLeast(1)
        val lines = wrapText(value, paint, maxWidth)
        val visibleLines = if (lines.size <= maxLines) {
            lines
        } else {
            lines.take(maxLines).toMutableList().apply {
                var lastLine = last()
                while (lastLine.isNotEmpty() && paint.measureText("$lastLine…") > maxWidth) {
                    lastLine = lastLine.dropLast(1)
                }
                this[this.lastIndex] = lastLine.trimEnd() + "…"
            }
        }
        val baselineOffset = -paint.fontMetrics.ascent
        canvas.save()
        canvas.clipRect(left, top, left + maxWidth, top + rowHeight)
        visibleLines.forEachIndexed { index, line ->
            canvas.drawText(line, left, top + baselineOffset + lineHeight * index, paint)
        }
        canvas.restore()
    }

    private fun drawPaperText(
        canvas: Canvas,
        value: String,
        left: Float,
        top: Float,
        maxWidth: Float,
        textSize: Float,
        color: Int = Color.rgb(23, 23, 23),
        bold: Boolean = false,
        family: String = "sans-serif",
        alignment: Paint.Align = Paint.Align.LEFT,
        fitToWidth: Boolean = false
    ) {
        if (value.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            typeface = Typeface.create(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
            textAlign = alignment
        }
        val targetWidth = if (fitToWidth) maxWidth * 0.9f else maxWidth
        if (fitToWidth && paint.measureText(value) > targetWidth) {
            paint.textSize = (paint.textSize * targetWidth / paint.measureText(value)).coerceAtLeast(8f)
        }
        val displayText = if (paint.measureText(value) <= maxWidth) {
            value
        } else {
            var end = value.length
            while (end > 0 && paint.measureText(value, 0, end) > maxWidth) end--
            value.substring(0, end)
        }
        val baseline = top - paint.fontMetrics.ascent
        canvas.save()
        canvas.clipRect(left, top, left + maxWidth, top + textSize * 1.4f)
        val anchor = when (alignment) {
            Paint.Align.RIGHT -> left + maxWidth
            Paint.Align.CENTER -> left + maxWidth / 2f
            else -> left
        }
        canvas.drawText(displayText, anchor, baseline, paint)
        canvas.restore()
    }

    private fun drawWrappedPaperText(
        canvas: Canvas,
        value: String,
        left: Float,
        top: Float,
        maxWidth: Float,
        bottom: Float,
        textSize: Float
    ) {
        if (value.isBlank()) return
        val lineHeight = 12f
        val maxLines = ((bottom - top) / lineHeight).toInt().coerceAtLeast(1)
        var paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(23, 23, 23)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            this.textSize = textSize
        }
        var lines = wrapText(value, paint, maxWidth)
        while (lines.size > maxLines && paint.textSize > 8f) {
            paint.textSize -= 0.5f
            lines = wrapText(value, paint, maxWidth)
        }
        if (lines.size > maxLines) {
            lines = lines.take(maxLines).toMutableList()
            val lastIndex = lines.lastIndex
            var lastLine = lines[lastIndex]
            val ellipsis = "…"
            while (lastLine.isNotEmpty() && paint.measureText(lastLine + ellipsis) > maxWidth) {
                lastLine = lastLine.dropLast(1)
            }
            lines[lastIndex] = lastLine.trimEnd() + ellipsis
        }
        val baselineOffset = -paint.fontMetrics.ascent
        canvas.save()
        canvas.clipRect(left, top, left + maxWidth, bottom)
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, left, top + baselineOffset + lineHeight * index, paint)
        }
        canvas.restore()
    }

    private fun wrapText(value: String, paint: Paint, maxWidth: Float): MutableList<String> {
        val lines = mutableListOf<String>()
        var currentLine = StringBuilder()
        value.trim().split(Regex("\\s+")).forEach { word ->
            var remaining = word
            while (remaining.isNotEmpty()) {
                val candidate = if (currentLine.isEmpty()) remaining else "${currentLine} $remaining"
                if (paint.measureText(candidate) <= maxWidth) {
                    currentLine = StringBuilder(candidate)
                    remaining = ""
                } else if (currentLine.isNotEmpty()) {
                    lines += currentLine.toString()
                    currentLine = StringBuilder()
                } else {
                    var end = remaining.length
                    while (end > 1 && paint.measureText(remaining.substring(0, end)) > maxWidth) end--
                    lines += remaining.substring(0, end)
                    remaining = remaining.substring(end)
                }
            }
        }
        if (currentLine.isNotEmpty()) lines += currentLine.toString()
        return lines
    }

    private fun customerAddress(document: BillDocument): String {
        val address = document.customerAddress
        val orderDetails = buildList {
            if (document.indentNo.isNotEmpty()) add("Indend No : ${document.indentNo}")
            if (document.poNo.isNotEmpty()) add("PO: ${document.poNo}")
        }
        return address + if (orderDetails.isEmpty()) "" else (if (address.isNotEmpty()) ", " else "") + orderDetails.joinToString(", ")
    }

    private fun formatDate(value: String): String {
        val parts = value.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else value
    }

    fun numberToWords(value: Double): String {
        if (value < 0 || value > 999999999.99) {
            return "${amountFormat.format(value)} Taka Only"
        }
        val paisaTotal = (value * 100).roundToLong()
        val taka = (paisaTotal / 100).toInt()
        val paisa = (paisaTotal % 100).toInt()
        if (taka == 0 && paisa == 0) return "Zero Taka Only"
        val crore = taka / 10000000
        var remainder = taka % 10000000
        val lac = remainder / 100000
        remainder %= 100000
        val thousand = remainder / 1000
        remainder %= 1000
        val hundred = remainder / 100
        remainder %= 100
        val parts = mutableListOf<String>()
        if (crore > 0) parts += "${small(crore)} Crore"
        if (lac > 0) parts += "${small(lac)} Lac"
        if (thousand > 0) parts += "${small(thousand)} Thousand"
        var words = parts.joinToString(" ")
        val lastGroup = hundred * 100 + remainder
        if (lastGroup > 0) {
            words += (if (words.isEmpty()) "" else " & ") + small(lastGroup)
        }
        if (words.isEmpty()) words = "Zero"
        words += " Taka"
        if (paisa > 0) words += " & ${small(paisa)} Paisa"
        return "$words Only"
    }

    private fun small(value: Int): String {
        val ones = arrayOf("Zero","One","Two","Three","Four","Five","Six","Seven","Eight","Nine","Ten","Eleven","Twelve","Thirteen","Fourteen","Fifteen","Sixteen","Seventeen","Eighteen","Nineteen")
        val tens = arrayOf("", "", "Twenty","Thirty","Forty","Fifty","Sixty","Seventy","Eighty","Ninety")
        var n = value
        val result = StringBuilder()
        if (n >= 100) {
            result.append(ones[n / 100]).append(" Hundred")
            n %= 100
            if (n > 0) result.append(" & ")
        }
        if (n >= 20) {
            result.append(tens[n / 10])
            n %= 10
            if (n > 0) result.append(" ").append(ones[n])
        } else if (n > 0) {
            result.append(ones[n])
        }
        return result.toString()
    }
}
