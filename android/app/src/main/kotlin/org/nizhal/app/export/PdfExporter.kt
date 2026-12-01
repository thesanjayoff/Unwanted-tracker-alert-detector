package org.nizhal.app.export

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.Typeface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.nizhal.app.data.db.AlertEntity
import org.nizhal.app.data.db.EvidenceNoteEntity
import org.nizhal.app.data.db.SightingEntity
import org.nizhal.app.ui.identityShortLabel

/**
 * Builds a timestamped, local, PDF evidence timeline for one tracker
 * identity -- the product spec's "export a timestamped local PDF
 * timeline" requirement. Nothing here touches the network; the file is
 * written under the app's own storage and only leaves the device if the
 * user explicitly shares it afterwards (see FileProvider in the
 * manifest).
 */
object PdfExporter {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun export(
        context: Context,
        identityKey: String,
        sightings: List<SightingEntity>,
        alerts: List<AlertEntity>,
        evidence: List<EvidenceNoteEntity>,
    ): File {
        val document = PdfDocument()
        val titlePaint = Paint().apply { textSize = 18f; isFakeBoldText = true }
        val bodyPaint = Paint().apply { textSize = 11f }
        val smallPaint = Paint().apply { textSize = 9f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC) }

        val pageWidth = 595
        val pageHeight = 842
        val margin = 40f
        var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, document.pages.size + 1).create())
        var canvas = page.canvas
        var y = margin + 20f

        fun newPageIfNeeded(linesNeeded: Int = 1) {
            if (y + linesNeeded * 16f > pageHeight - margin) {
                document.finishPage(page)
                page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, document.pages.size + 1).create())
                canvas = page.canvas
                y = margin
            }
        }

        canvas.drawText("Nizhal evidence timeline", margin, y, titlePaint)
        y += 24f
        canvas.drawText("Tracker: ${identityShortLabel(identityKey)}", margin, y, bodyPaint)
        y += 16f
        canvas.drawText("Exported: ${dateFormat.format(Date())}", margin, y, bodyPaint)
        y += 16f
        canvas.drawText(
            "This record was generated entirely on the user's device from locally stored BLE sighting data. " +
                "It is a confidence-based assessment, not proof of intent or identity. Dates/times reflect this phone's clock.",
            margin, y, smallPaint,
        )
        y += 24f

        canvas.drawText("Alerts (${alerts.size})", margin, y, titlePaint)
        y += 20f
        for (alert in alerts) {
            newPageIfNeeded(3)
            canvas.drawText("${dateFormat.format(Date((alert.createdAt * 1000).toLong()))} -- ${alert.level.uppercase()}", margin, y, bodyPaint)
            y += 14f
            canvas.drawText("Confidence: ${(alert.confidence * 100).toInt()}%  Category: ${alert.category ?: "n/a"}", margin + 10f, y, smallPaint)
            y += 18f
        }

        y += 10f
        newPageIfNeeded(2)
        canvas.drawText("Sighting history (${sightings.size} recorded)", margin, y, titlePaint)
        y += 20f
        for (sighting in sightings) {
            newPageIfNeeded(1)
            val place = if (sighting.lat != null && sighting.lon != null) {
                "%.4f, %.4f (+/-%.0fm, %s)".format(sighting.lat, sighting.lon, sighting.accuracyM ?: 0.0, sighting.locationSource ?: "?")
            } else {
                "no location fix"
            }
            canvas.drawText(
                "${dateFormat.format(Date((sighting.timestamp * 1000).toLong()))}  RSSI ${sighting.rssi ?: "?"}  $place",
                margin, y, smallPaint,
            )
            y += 13f
        }

        y += 10f
        newPageIfNeeded(2)
        canvas.drawText("Evidence notes (${evidence.size})", margin, y, titlePaint)
        y += 20f
        for (note in evidence) {
            newPageIfNeeded(2)
            canvas.drawText(dateFormat.format(Date((note.timestamp * 1000).toLong())), margin, y, smallPaint)
            y += 14f
            note.note?.let {
                canvas.drawText(it, margin + 10f, y, bodyPaint)
                y += 14f
            }
            note.photoPath?.let { path ->
                val bitmap = runCatching { BitmapFactory.decodeFile(File(context.filesDir, path).absolutePath) }.getOrNull()
                if (bitmap != null) {
                    newPageIfNeeded(10)
                    val scale = minOf(200f / bitmap.width, 200f / bitmap.height)
                    val scaled = android.graphics.Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
                    canvas.drawBitmap(scaled, margin + 10f, y, null)
                    y += scaled.height + 10f
                }
            }
        }

        document.finishPage(page)

        val outDir = File(context.filesDir, "evidence_exports").apply { mkdirs() }
        val outFile = File(outDir, "evidence_${identityKey.replace(':', '_')}_${System.currentTimeMillis()}.pdf")
        document.writeTo(outFile.outputStream())
        document.close()
        return outFile
    }
}
