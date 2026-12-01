package com.mhtmlexplorer

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.nio.charset.Charset

data class ArchiveResource(
    var fileName: String,
    val mimeType: String,
    val contentType: String,
    val data: ByteArray,
    val contentLocation: String?,
    val contentId: String?
) {
    var cachedFile: java.io.File? = null

    val isImage: Boolean
        get() = mimeType.startsWith("image/", ignoreCase = true)
}

data class ParsedArchive(
    val html: String,
    val htmlBaseLocation: String?,
    val pageTitle: String,
    val resources: MutableList<ArchiveResource>
)

object MhtmlArchiveParser {

    fun parse(input: ByteArray): ParsedArchive {
        if (input.isEmpty()) {
            throw IllegalArgumentException("The selected file is empty.")
        }

        val source = String(input, Charsets.ISO_8859_1).removePrefix("\uFEFF")
        val rootEntity = splitHeaderAndBody(source)
        val rootContentType = rootEntity.first["content-type"] ?: ""
        val boundary = parameter(rootContentType, "boundary")
            ?: throw IllegalArgumentException("This file does not contain a supported MHTML boundary.")

        val entities = splitMultipart(rootEntity.second, boundary)
        if (entities.isEmpty()) {
            throw IllegalArgumentException("No MIME parts were found in this MHTML file.")
        }

        val startId = normalizeContentId(parameter(rootContentType, "start"))
        val htmlPart = entities.firstOrNull {
            normalizeContentId(it.headers["content-id"]) == startId && startId.isNotEmpty()
        } ?: entities.firstOrNull {
            (it.headers["content-type"] ?: "").startsWith("text/html", ignoreCase = true)
        } ?: throw IllegalArgumentException("No HTML page was found inside this MHTML file.")

        val htmlType = htmlPart.headers["content-type"] ?: "text/html; charset=utf-8"
        val htmlCharset = charsetFrom(htmlType)
        val html = String(htmlPart.data, htmlCharset)
        val baseLocation = htmlPart.headers["content-location"]

        val resources = mutableListOf<ArchiveResource>()
        entities.forEachIndexed { index, part ->
            if (part !== htmlPart) {
                val contentType = part.headers["content-type"] ?: "application/octet-stream"
                val mimeType = contentType.substringBefore(";").trim().ifBlank {
                    "application/octet-stream"
                }
                val rawName = filenameFrom(part.headers, part.headers["content-location"])
                val name = safeFileName(rawName, index, mimeType)
                resources.add(
                    ArchiveResource(
                        fileName = name,
                        mimeType = mimeType,
                        contentType = contentType,
                        data = part.data,
                        contentLocation = part.headers["content-location"],
                        contentId = part.headers["content-id"]
                    )
                )
            }
        }

        val title = Regex("(?is)<title[^>]*>(.*?)</title>")
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace(Regex("<[^>]+>"), "")
            ?.replace("&amp;", "&")
            ?.replace("&lt;", "<")
            ?.replace("&gt;", ">")
            ?.trim()
            ?.take(120)
            .orEmpty()
            .ifBlank { "Saved web page" }

        return ParsedArchive(html, baseLocation, title, resources)
    }

    private data class MimeEntity(
        val headers: Map<String, String>,
        val data: ByteArray
    )

    private fun splitMultipart(body: String, boundary: String): List<MimeEntity> {
        val marker = "--" + boundary
        val result = mutableListOf<MimeEntity>()
        var position = body.indexOf(marker)

        while (position >= 0) {
            position += marker.length

            if (body.startsWith("--", position)) {
                break
            }

            if (body.startsWith("\r\n", position)) {
                position += 2
            } else if (body.startsWith("\n", position)) {
                position += 1
            }

            val nextBoundary = body.indexOf(marker, position)
            val section = if (nextBoundary >= 0) {
                body.substring(position, nextBoundary)
            } else {
                body.substring(position)
            }.trimEnd('\r', '\n')

            if (section.isNotBlank()) {
                val entity = splitHeaderAndBody(section)
                val transferEncoding = entity.first["content-transfer-encoding"]
                    ?.trim()
                    ?.lowercase()
                    .orEmpty()
                val decoded = decodeBody(entity.second, transferEncoding)
                result.add(MimeEntity(entity.first, decoded))
            }

            if (nextBoundary < 0) {
                break
            }
            position = nextBoundary
        }

        return result
    }

    private fun splitHeaderAndBody(entity: String): Pair<Map<String, String>, String> {
        val crlfSeparator = entity.indexOf("\r\n\r\n")
        val lfSeparator = entity.indexOf("\n\n")
        val separator = when {
            crlfSeparator >= 0 -> crlfSeparator
            lfSeparator >= 0 -> lfSeparator
            else -> -1
        }

        if (separator < 0) {
            return Pair(emptyMap(), entity)
        }

        val separatorLength = if (separator == crlfSeparator) 4 else 2
        val headerText = entity.substring(0, separator)
        val body = entity.substring(separator + separatorLength)
        return Pair(parseHeaders(headerText), body)
    }

    private fun parseHeaders(source: String): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        var currentName: String? = null

        source.replace("\r\n", "\n").split('\n').forEach { line ->
            if ((line.startsWith(" ") || line.startsWith("\t")) && currentName != null) {
                val key = currentName!!
                headers[key] = (headers[key].orEmpty() + " " + line.trim()).trim()
            } else {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase()
                    headers[key] = line.substring(colon + 1).trim()
                    currentName = key
                }
            }
        }
        return headers
    }

    private fun decodeBody(body: String, transferEncoding: String): ByteArray {
        return when (transferEncoding) {
            "base64" -> {
                val clean = body.replace(Regex("\\s+"), "")
                try {
                    Base64.decode(clean, Base64.DEFAULT)
                } catch (exception: IllegalArgumentException) {
                    throw IllegalArgumentException("A Base64 MIME part could not be decoded.", exception)
                }
            }
            "quoted-printable" -> decodeQuotedPrintable(body)
            else -> body.toByteArray(Charsets.ISO_8859_1)
        }
    }

    private fun decodeQuotedPrintable(source: String): ByteArray {
        val bytes = source.toByteArray(Charsets.ISO_8859_1)
        val output = ByteArrayOutputStream(bytes.size)
        var index = 0

        while (index < bytes.size) {
            val value = bytes[index].toInt() and 0xFF

            if (value == 61 && index + 1 < bytes.size) {
                if (bytes[index + 1] == 13.toByte() &&
                    index + 2 < bytes.size &&
                    bytes[index + 2] == 10.toByte()
                ) {
                    index += 3
                    continue
                }

                if (bytes[index + 1] == 10.toByte()) {
                    index += 2
                    continue
                }

                if (index + 2 < bytes.size) {
                    val high = Character.digit(bytes[index + 1].toInt().toChar(), 16)
                    val low = Character.digit(bytes[index + 2].toInt().toChar(), 16)
                    if (high >= 0 && low >= 0) {
                        output.write((high shl 4) or low)
                        index += 3
                        continue
                    }
                }
            }

            output.write(value)
            index += 1
        }

        return output.toByteArray()
    }

    private fun parameter(header: String, name: String): String? {
        val pattern = Regex(
            "(?i)" + Regex.escape(name) +
                "\\s*=\\s*(?:\"([^\"]+)\"|'([^']+)'|([^;\\s]+))"
        )
        val match = pattern.find(header) ?: return null
        return match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim()
    }

    private fun charsetFrom(contentType: String): Charset {
        val name = parameter(contentType, "charset") ?: "UTF-8"
        return try {
            Charset.forName(name)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
    }

    private fun normalizeContentId(value: String?): String {
        return value.orEmpty().trim().removePrefix("<").removeSuffix(">").trim()
    }

    private fun filenameFrom(
        headers: Map<String, String>,
        contentLocation: String?
    ): String {
        val disposition = headers["content-disposition"].orEmpty()
        val encodedName = Regex("(?i)filename\\*\\s*=\\s*([^;]+)").find(disposition)
            ?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trim('"')
        if (!encodedName.isNullOrBlank()) {
            val decoded = encodedName.substringAfter("''", encodedName)
            return try {
                URLDecoder.decode(decoded, "UTF-8")
            } catch (_: Exception) {
                decoded
            }
        }

        val dispositionName = parameter(disposition, "filename")
        if (!dispositionName.isNullOrBlank()) {
            return dispositionName
        }

        val typeName = parameter(headers["content-type"].orEmpty(), "name")
        if (!typeName.isNullOrBlank()) {
            return typeName
        }

        val location = contentLocation.orEmpty().substringBefore("?").substringBefore("#")
        val lastSegment = location.replace('\\', '/').substringAfterLast('/')
        if (lastSegment.isNotBlank()) {
            return try {
                URLDecoder.decode(lastSegment, "UTF-8")
            } catch (_: Exception) {
                lastSegment
            }
        }

        return ""
    }

    private fun safeFileName(candidate: String, index: Int, mimeType: String): String {
        var name = candidate.replace('\\', '/').substringAfterLast('/')
            .replace(Regex("[\\r\\n]"), "")
            .trim()
        if (name.isBlank() || name == "." || name == "..") {
            val extension = extensionFor(mimeType)
            name = "resource_" + index.toString().padStart(3, '0') + extension
        }
        return name.take(180)
    }

    private fun extensionFor(mimeType: String): String {
        return when (mimeType.lowercase()) {
            "image/jpeg" -> ".jpg"
            "image/png" -> ".png"
            "image/gif" -> ".gif"
            "image/webp" -> ".webp"
            "image/svg+xml" -> ".svg"
            "image/bmp" -> ".bmp"
            "text/css" -> ".css"
            "text/javascript", "application/javascript" -> ".js"
            "font/woff" -> ".woff"
            "font/woff2" -> ".woff2"
            else -> ".bin"
        }
    }
}
