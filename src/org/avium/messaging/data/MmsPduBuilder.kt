package org.avium.messaging.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * Self-contained OMA MMS 1.2 (WAP-209) M-Send.req PDU encoder and image compressor.
 * Produces standard binary PDUs accepted directly by Android's MmsService
 * via SmsManager.sendMultimediaMessage().
 */
object MmsPduBuilder {

    private const val HEADER_CONTENT_TYPE = 0x84
    private const val HEADER_FROM = 0x89
    private const val HEADER_MESSAGE_TYPE = 0x8C
    private const val HEADER_MMS_VERSION = 0x8D
    private const val HEADER_TO = 0x97
    private const val HEADER_TRANSACTION_ID = 0x98

    private const val MESSAGE_TYPE_SEND_REQ = 0x80
    private const val MMS_VERSION_1_2 = 0x92 // major 1, minor 2 -> 0x12 | 0x80
    private const val FROM_INSERT_ADDRESS_TOKEN = 0x81

    // WSP Well-Known Content-Type values (OR'd with 0x80)
    private const val CT_TEXT_PLAIN = 0x83 // 0x03 | 0x80
    private const val CT_IMAGE_JPEG = 0x9E // 0x1E | 0x80
    private const val CT_MULTIPART_MIXED = 0xA3 // 0x23 | 0x80

    private const val PARAM_CHARSET = 0x81
    private const val CHARSET_UTF8_SHORT = 0xEA // 106 | 0x80

    private const val MAX_MMS_IMAGE_BYTES = 260 * 1024
    private const val MAX_MMS_IMAGE_DIM = 1280

    fun compressImageToJpeg(context: Context, uri: Uri): ByteArray? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sampleSize = 1
            while (
                bounds.outWidth / (sampleSize * 2) >= MAX_MMS_IMAGE_DIM ||
                bounds.outHeight / (sampleSize * 2) >= MAX_MMS_IMAGE_DIM
            ) {
                sampleSize *= 2
            }

            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return@runCatching null

            var bitmap = applyExifOrientation(decoded, orientation ?: ExifInterface.ORIENTATION_NORMAL)
            val maxSide = maxOf(bitmap.width, bitmap.height)
            if (maxSide > MAX_MMS_IMAGE_DIM) {
                val scale = MAX_MMS_IMAGE_DIM.toFloat() / maxSide.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
                if (scaled !== bitmap) {
                    bitmap.recycle()
                    bitmap = scaled
                }
            }

            try {
                val out = ByteArrayOutputStream()
                var quality = 86
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                while (out.size() > MAX_MMS_IMAGE_BYTES && quality > 30) {
                    out.reset()
                    quality -= 12
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                }
                if (out.size() > MAX_MMS_IMAGE_BYTES) {
                    val smaller = Bitmap.createScaledBitmap(
                        bitmap,
                        (bitmap.width * 2 / 3).coerceAtLeast(1),
                        (bitmap.height * 2 / 3).coerceAtLeast(1),
                        true,
                    )
                    out.reset()
                    smaller.compress(Bitmap.CompressFormat.JPEG, 60, out)
                    if (smaller !== bitmap) smaller.recycle()
                }
                out.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
            }
            rotated
        }.getOrDefault(bitmap)
    }

    fun buildSendReqPdu(
        recipients: List<String>,
        textBody: String?,
        jpegBytes: ByteArray?,
        transactionId: String = "T${UUID.randomUUID().toString().replace("-", "").take(12)}",
    ): ByteArray {
        val out = ByteArrayOutputStream()

        // 1. X-Mms-Message-Type: m-send-req
        out.write(HEADER_MESSAGE_TYPE)
        out.write(MESSAGE_TYPE_SEND_REQ)

        // 2. X-Mms-Transaction-Id
        out.write(HEADER_TRANSACTION_ID)
        writeTextString(out, transactionId)

        // 3. X-Mms-MMS-Version: 1.2
        out.write(HEADER_MMS_VERSION)
        out.write(MMS_VERSION_1_2)

        // 4. From: insert-address-token (Value-length=1, 0x81)
        out.write(HEADER_FROM)
        out.write(1)
        out.write(FROM_INSERT_ADDRESS_TOKEN)

        // 5. To: recipient(s)
        for (raw in recipients) {
            val formatted = formatMmsAddress(raw)
            if (formatted.isNotEmpty()) {
                out.write(HEADER_TO)
                writeTextString(out, formatted)
            }
        }

        // 6. Content-Type: application/vnd.wap.multipart.mixed (must be final header before body)
        out.write(HEADER_CONTENT_TYPE)
        out.write(CT_MULTIPART_MIXED)

        // 7. Multipart body
        val parts = ArrayList<Pair<ByteArray, ByteArray>>(2)
        val trimmedText = textBody?.trim().orEmpty()
        if (trimmedText.isNotEmpty()) {
            val textHeader = byteArrayOf(
                3,
                CT_TEXT_PLAIN.toByte(),
                PARAM_CHARSET.toByte(),
                CHARSET_UTF8_SHORT.toByte(),
            )
            parts.add(textHeader to trimmedText.toByteArray(Charsets.UTF_8))
        }
        if (jpegBytes != null && jpegBytes.isNotEmpty()) {
            val imgHeader = byteArrayOf(CT_IMAGE_JPEG.toByte())
            parts.add(imgHeader to jpegBytes)
        }

        writeUintvar(out, parts.size)
        for ((partHeader, partData) in parts) {
            writeUintvar(out, partHeader.size)
            writeUintvar(out, partData.size)
            out.write(partHeader)
            out.write(partData)
        }

        return out.toByteArray()
    }

    private fun formatMmsAddress(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""
        return if (cleaned.contains("@")) {
            cleaned
        } else {
            val digits = cleaned.filter { it.isDigit() || it == '+' }
            if (digits.isEmpty()) "" else "$digits/TYPE=PLMN"
        }
    }

    private fun writeTextString(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.US_ASCII)
        if (bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) >= 0x80) {
            out.write(0x7F)
        }
        out.write(bytes)
        out.write(0x00)
    }

    private fun writeUintvar(out: ByteArrayOutputStream, value: Int) {
        var v = value
        val buf = ByteArray(5)
        var idx = 0
        buf[idx++] = (v and 0x7F).toByte()
        v = v ushr 7
        while (v > 0) {
            buf[idx++] = ((v and 0x7F) or 0x80).toByte()
            v = v ushr 7
        }
        for (i in idx - 1 downTo 0) {
            out.write(buf[i].toInt() and 0xFF)
        }
    }
}
