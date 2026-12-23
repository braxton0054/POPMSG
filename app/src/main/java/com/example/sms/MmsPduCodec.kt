package com.example.sms

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

data class MmsNotificationInfo(
    val transactionId: String,
    val contentLocation: String,
    val from: String,
    val subject: String,
    val messageSize: Long
)

data class ParsedMmsPart(
    val mimeType: String,
    val contentId: String,
    val fileName: String,
    val text: String?,
    val data: ByteArray
)

data class ParsedMmsMessage(
    val transactionId: String,
    val from: String,
    val dateMs: Long,
    val subject: String,
    val parts: List<ParsedMmsPart>
)

data class OutgoingMmsPart(
    val mimeType: String,
    val fileName: String,
    val data: ByteArray
)

/**
 * Pure Kotlin WAP/MMS binary PDU codec (OMA MMS Encapsulation 1.3 / WSP).
 * Supports parsing M-Notification.ind & M-Retrieve.conf and encoding M-Send.req
 * for text, image, and audio attachments without hidden Android framework APIs.
 */
object MmsPduCodec {
    private const val HEADER_DATE = 0x85
    private const val HEADER_FROM = 0x89
    private const val HEADER_CONTENT_LOCATION = 0x83
    private const val HEADER_CONTENT_TYPE = 0x84
    private const val HEADER_MESSAGE_TYPE = 0x8C
    private const val HEADER_MESSAGE_SIZE = 0x8E
    private const val HEADER_MMS_VERSION = 0x8D
    private const val HEADER_SUBJECT = 0x96
    private const val HEADER_TO = 0x97
    private const val HEADER_TRANSACTION_ID = 0x98
    private const val HEADER_MESSAGE_CLASS = 0x8A

    private const val MESSAGE_TYPE_SEND_REQ = 0x80
    private const val MESSAGE_TYPE_NOTIFICATION_IND = 0x82
    private const val MESSAGE_TYPE_RETRIEVE_CONF = 0x84

    private const val MMS_VERSION_1_3 = 0x93
    private const val FROM_ADDRESS_PRESENT_TOKEN = 0x80
    private const val FROM_INSERT_ADDRESS_TOKEN = 0x81

    private const val PARAM_NAME = 0x85
    private const val PARAM_TYPE = 0x89
    private const val PARAM_CHARSET = 0x81
    private const val PARAM_CONTENT_ID = 0xC0
    private const val PARAM_CONTENT_LOCATION = 0x8E

    private const val WELL_KNOWN_MULTIPART_MIXED = 0x23
    private const val WELL_KNOWN_MULTIPART_RELATED = 0x33

    private val WELL_KNOWN_CONTENT_TYPES = mapOf(
        0x00 to "*/*",
        0x01 to "text/*",
        0x03 to "text/plain",
        0x02 to "text/html",
        0x0B to "text/x-vCard",
        0x1C to "image/*",
        0x1D to "image/gif",
        0x1E to "image/jpeg",
        0x1F to "image/tiff",
        0x20 to "image/png",
        0x21 to "image/vnd.wap.wbmp",
        0x23 to "application/vnd.wap.multipart.mixed",
        0x26 to "application/vnd.wap.multipart.alternative",
        0x33 to "application/vnd.wap.multipart.related",
        0x36 to "application/smil",
        0x3C to "audio/amr",
        0x3D to "audio/mp4",
        0x3E to "audio/mpeg",
        0x3F to "audio/wav"
    )

    private val WELL_KNOWN_BY_MIME = mapOf(
        "text/plain" to 0x03,
        "image/gif" to 0x1D,
        "image/jpeg" to 0x1E,
        "image/jpg" to 0x1E,
        "image/png" to 0x20,
        "application/vnd.wap.multipart.mixed" to WELL_KNOWN_MULTIPART_MIXED,
        "application/vnd.wap.multipart.related" to WELL_KNOWN_MULTIPART_RELATED
    )

    fun parseNotificationInd(pdu: ByteArray): MmsNotificationInfo? {
        if (pdu.isEmpty()) return null
        val reader = ByteReader(pdu)
        var messageType = -1
        var transactionId = ""
        var contentLocation = ""
        var from = ""
        var subject = ""
        var messageSize = 0L

        while (reader.hasMore()) {
            val header = reader.readUint8()
            if (header < 0x80) break
            when (header) {
                HEADER_MESSAGE_TYPE -> messageType = reader.readUint8()
                HEADER_TRANSACTION_ID -> transactionId = reader.readTextString()
                HEADER_MMS_VERSION -> reader.readUint8()
                HEADER_MESSAGE_CLASS -> {
                    val peek = reader.peekUint8()
                    if (peek >= 0x80) reader.readUint8() else reader.readTextString()
                }
                HEADER_MESSAGE_SIZE -> messageSize = reader.readLongInteger()
                HEADER_CONTENT_LOCATION -> contentLocation = reader.readTextString()
                HEADER_FROM -> from = reader.readFromValue()
                HEADER_SUBJECT -> subject = reader.readEncodedStringValue()
                HEADER_CONTENT_TYPE -> break
                else -> {
                    if (!reader.skipGenericValue()) break
                }
            }
        }

        if (messageType != MESSAGE_TYPE_NOTIFICATION_IND || contentLocation.isBlank()) {
            return null
        }
        return MmsNotificationInfo(
            transactionId = transactionId.ifBlank { UUID.randomUUID().toString().take(12) },
            contentLocation = contentLocation.trim(),
            from = cleanAddress(from),
            subject = subject.trim(),
            messageSize = messageSize
        )
    }

    fun parseRetrieveConf(pdu: ByteArray, fallbackTimestampMs: Long = System.currentTimeMillis()): ParsedMmsMessage? {
        if (pdu.isEmpty()) return null
        val reader = ByteReader(pdu)
        var messageType = -1
        var transactionId = ""
        var from = ""
        var dateMs = fallbackTimestampMs
        var subject = ""
        var isMultipart = false

        while (reader.hasMore()) {
            val header = reader.readUint8()
            if (header < 0x80) break
            when (header) {
                HEADER_MESSAGE_TYPE -> messageType = reader.readUint8()
                HEADER_TRANSACTION_ID -> transactionId = reader.readTextString()
                HEADER_MMS_VERSION -> reader.readUint8()
                HEADER_DATE -> {
                    val seconds = reader.readLongInteger()
                    if (seconds > 0L) dateMs = seconds * 1000L
                }
                HEADER_FROM -> from = reader.readFromValue()
                HEADER_SUBJECT -> subject = reader.readEncodedStringValue()
                HEADER_CONTENT_TYPE -> {
                    val (mime, _) = reader.readContentTypeValue()
                    isMultipart = mime.startsWith("application/vnd.wap.multipart")
                    break
                }
                else -> {
                    if (!reader.skipGenericValue()) break
                }
            }
        }

        if (messageType != MESSAGE_TYPE_RETRIEVE_CONF && messageType != MESSAGE_TYPE_SEND_REQ) {
            return null
        }

        val parts = if (isMultipart && reader.hasMore()) {
            parseMultipartBody(reader)
        } else {
            emptyList()
        }

        return ParsedMmsMessage(
            transactionId = transactionId,
            from = cleanAddress(from),
            dateMs = dateMs,
            subject = subject.trim(),
            parts = parts
        )
    }

    fun buildSendReq(
        toAddress: String,
        textBody: String?,
        attachments: List<OutgoingMmsPart>,
        transactionId: String = "tx_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // X-Mms-Message-Type: m-send-req
        out.write(HEADER_MESSAGE_TYPE)
        out.write(MESSAGE_TYPE_SEND_REQ)
        // X-Mms-Transaction-Id
        out.write(HEADER_TRANSACTION_ID)
        writeTextString(out, transactionId)
        // X-Mms-MMS-Version: 1.3
        out.write(HEADER_MMS_VERSION)
        out.write(MMS_VERSION_1_3)
        // From: Insert-address-token
        out.write(HEADER_FROM)
        out.write(1) // value length
        out.write(FROM_INSERT_ADDRESS_TOKEN)
        // To:
        out.write(HEADER_TO)
        val formattedTo = formatAddressForPdu(toAddress)
        writeTextString(out, formattedTo)
        // Content-Type: application/vnd.wap.multipart.mixed
        out.write(HEADER_CONTENT_TYPE)
        out.write(0x80 or WELL_KNOWN_MULTIPART_MIXED)

        val allParts = mutableListOf<OutgoingMmsPart>()
        if (!textBody.isNullOrBlank()) {
            allParts.add(
                OutgoingMmsPart(
                    mimeType = "text/plain",
                    fileName = "text_0.txt",
                    data = textBody.toByteArray(StandardCharsets.UTF_8)
                )
            )
        }
        allParts.addAll(attachments)

        writeUintVar(out, allParts.size)
        allParts.forEachIndexed { index, part ->
            val headersOut = ByteArrayOutputStream()
            writeContentTypeWithParams(headersOut, part.mimeType, part.fileName)
            // Content-ID
            headersOut.write(PARAM_CONTENT_ID)
            writeTextString(headersOut, "<part_$index>")
            // Content-Location
            headersOut.write(PARAM_CONTENT_LOCATION)
            writeTextString(headersOut, part.fileName.ifBlank { "part_$index" })

            val headerBytes = headersOut.toByteArray()
            writeUintVar(out, headerBytes.size)
            writeUintVar(out, part.data.size)
            out.write(headerBytes)
            out.write(part.data)
        }
        return out.toByteArray()
    }

    private fun parseMultipartBody(reader: ByteReader): List<ParsedMmsPart> {
        val count = reader.readUintVar()
        if (count !in 1..64) return emptyList()
        val parts = mutableListOf<ParsedMmsPart>()
        for (i in 0 until count) {
            if (!reader.hasMore()) break
            val headersLen = reader.readUintVar()
            val dataLen = reader.readUintVar()
            if (headersLen < 0 || dataLen < 0 || reader.remaining() < headersLen + dataLen) break

            val headerBytes = reader.readBytes(headersLen)
            val dataBytes = reader.readBytes(dataLen)
            val hr = ByteReader(headerBytes)
            val (mimeType, params) = hr.readContentTypeValue()
            var contentId = params["cid"].orEmpty()
            var fileName = params["name"].orEmpty()

            while (hr.hasMore()) {
                val h = hr.readUint8()
                when (h) {
                    PARAM_CONTENT_ID -> {
                        val v = hr.readTextString()
                        if (contentId.isBlank()) contentId = v.trim('<', '>')
                    }
                    PARAM_CONTENT_LOCATION -> {
                        val v = hr.readTextString()
                        if (fileName.isBlank()) fileName = v
                    }
                    else -> {
                        if (!hr.skipGenericValue()) break
                    }
                }
            }

            val lowerMime = mimeType.lowercase().ifBlank { "application/octet-stream" }
            if (lowerMime == "application/smil") continue

            val text = if (lowerMime.startsWith("text/plain")) {
                String(dataBytes, StandardCharsets.UTF_8)
            } else {
                null
            }
            parts.add(
                ParsedMmsPart(
                    mimeType = lowerMime,
                    contentId = contentId.ifBlank { "part_$i" },
                    fileName = fileName.ifBlank { defaultFileName(lowerMime, i) },
                    text = text,
                    data = dataBytes
                )
            )
        }
        return parts
    }

    private fun defaultFileName(mime: String, index: Int): String = when {
        mime.startsWith("text/plain") -> "text_$index.txt"
        mime == "image/png" -> "image_$index.png"
        mime == "image/gif" -> "image_$index.gif"
        mime.startsWith("image/") -> "image_$index.jpg"
        mime == "audio/mpeg" -> "audio_$index.mp3"
        mime == "audio/wav" -> "audio_$index.wav"
        mime == "audio/amr" -> "audio_$index.amr"
        mime.startsWith("audio/") -> "audio_$index.m4a"
        else -> "part_$index.bin"
    }

    private fun formatAddressForPdu(raw: String): String {
        val clean = raw.trim()
        return if (clean.contains("@") || clean.endsWith("/TYPE=PLMN")) {
            clean
        } else {
            "$clean/TYPE=PLMN"
        }
    }

    fun cleanAddress(raw: String): String {
        return raw.trim()
            .substringBefore("/TYPE=")
            .trim()
    }

    private fun writeContentTypeWithParams(out: ByteArrayOutputStream, mimeType: String, fileName: String) {
        val cleanMime = mimeType.lowercase().substringBefore(';').trim()
        val wellKnown = WELL_KNOWN_BY_MIME[cleanMime]
        val body = ByteArrayOutputStream()
        if (wellKnown != null) {
            body.write(0x80 or wellKnown)
        } else {
            writeTextString(body, cleanMime)
        }
        if (cleanMime == "text/plain") {
            // UTF-8 charset well-known integer = 106 (0x6A)
            body.write(PARAM_CHARSET)
            body.write(0x80 or 0x6A)
        } else if (fileName.isNotBlank()) {
            body.write(PARAM_NAME)
            writeTextString(body, fileName)
        }
        val bytes = body.toByteArray()
        if (bytes.size < 31) {
            out.write(bytes.size)
        } else {
            out.write(31)
            writeUintVar(out, bytes.size)
        }
        out.write(bytes)
    }

    private fun writeTextString(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        if (bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) >= 0x80) {
            out.write(0x7F) // quote non-ASCII start
        }
        out.write(bytes)
        out.write(0x00)
    }

    private fun writeUintVar(out: ByteArrayOutputStream, value: Int) {
        var v = value.coerceAtLeast(0)
        val tmp = ByteArray(5)
        var idx = 0
        tmp[idx++] = (v and 0x7F).toByte()
        v = v ushr 7
        while (v > 0) {
            tmp[idx++] = ((v and 0x7F) or 0x80).toByte()
            v = v ushr 7
        }
        for (i in idx - 1 downTo 0) {
            out.write(tmp[i].toInt() and 0xFF)
        }
    }

    private class ByteReader(private val data: ByteArray) {
        var pos: Int = 0
        fun hasMore(): Boolean = pos < data.size
        fun remaining(): Int = (data.size - pos).coerceAtLeast(0)
        fun peekUint8(): Int = if (hasMore()) data[pos].toInt() and 0xFF else -1
        fun readUint8(): Int = if (hasMore()) data[pos++].toInt() and 0xFF else 0

        fun readBytes(len: Int): ByteArray {
            val safe = len.coerceIn(0, remaining())
            val slice = data.copyOfRange(pos, pos + safe)
            pos += safe
            return slice
        }

        fun readUintVar(): Int {
            var result = 0
            var count = 0
            while (hasMore() && count < 5) {
                val b = readUint8()
                result = (result shl 7) or (b and 0x7F)
                count++
                if ((b and 0x80) == 0) break
            }
            return result
        }

        fun readValueLength(): Int {
            val first = readUint8()
            return if (first < 31) first else if (first == 31) readUintVar() else 0
        }

        fun readLongInteger(): Long {
            val len = readUint8().coerceAtMost(8)
            var v = 0L
            for (i in 0 until len) {
                v = (v shl 8) or readUint8().toLong()
            }
            return v
        }

        fun readTextString(): String {
            if (!hasMore()) return ""
            if (peekUint8() == 0x7F) readUint8()
            val start = pos
            while (hasMore() && data[pos] != 0.toByte()) {
                pos++
            }
            val text = String(data, start, pos - start, StandardCharsets.UTF_8)
            if (hasMore() && data[pos] == 0.toByte()) pos++
            return text
        }

        fun readEncodedStringValue(): String {
            if (!hasMore()) return ""
            val peek = peekUint8()
            return if (peek < 32) {
                val len = readValueLength()
                val end = (pos + len).coerceAtMost(data.size)
                if (pos < end && peekUint8() >= 0x80) {
                    readUint8() // skip charset
                }
                val bytes = data.copyOfRange(pos, end)
                pos = end
                String(bytes, StandardCharsets.UTF_8).trimEnd('\u0000')
            } else {
                readTextString()
            }
        }

        fun readFromValue(): String {
            val len = readValueLength()
            val end = (pos + len).coerceAtMost(data.size)
            if (pos >= end) return ""
            val token = readUint8()
            val value = if (token == FROM_ADDRESS_PRESENT_TOKEN) {
                val s = readEncodedStringValue()
                s
            } else {
                ""
            }
            pos = end
            return value
        }

        fun readContentTypeValue(): Pair<String, Map<String, String>> {
            if (!hasMore()) return "" to emptyMap()
            val first = peekUint8()
            val params = mutableMapOf<String, String>()
            val mime = when {
                first >= 0x80 -> {
                    val idx = readUint8() and 0x7F
                    WELL_KNOWN_CONTENT_TYPES[idx] ?: "application/octet-stream"
                }
                first < 32 -> {
                    val len = readValueLength()
                    val end = (pos + len).coerceAtMost(data.size)
                    val innerMime = if (pos < end && peekUint8() >= 0x80) {
                        val idx = readUint8() and 0x7F
                        WELL_KNOWN_CONTENT_TYPES[idx] ?: "application/octet-stream"
                    } else {
                        readTextString()
                    }
                    while (pos < end) {
                        val param = readUint8()
                        when (param) {
                            PARAM_NAME -> params["name"] = readTextString()
                            PARAM_CHARSET -> {
                                if (pos < end && peekUint8() >= 0x80) readUint8() else readTextString()
                            }
                            PARAM_TYPE -> {
                                if (pos < end && peekUint8() >= 0x80) readUint8() else readTextString()
                            }
                            else -> {
                                if (pos < end) {
                                    if (peekUint8() >= 0x80) readUint8() else readTextString()
                                }
                            }
                        }
                    }
                    pos = end
                    innerMime
                }
                else -> readTextString()
            }
            return mime to params
        }

        fun skipGenericValue(): Boolean {
            if (!hasMore()) return false
            val peek = peekUint8()
            when {
                peek >= 0x80 -> readUint8()
                peek < 32 -> {
                    val len = readValueLength()
                    pos = (pos + len).coerceAtMost(data.size)
                }
                else -> readTextString()
            }
            return true
        }
    }
}
