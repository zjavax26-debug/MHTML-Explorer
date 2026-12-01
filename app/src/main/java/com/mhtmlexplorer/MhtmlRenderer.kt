package com.mhtmlexplorer

import java.io.File
import java.net.URL
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.Charset

data class PreparedArchive(
    val html: String,
    val title: String,
    val resources: List<ArchiveResource>,
    val cacheDirectory: File
)

object MhtmlRenderer {

    fun prepare(archive: ParsedArchive, cacheRoot: File): PreparedArchive {
        val directory = File(cacheRoot, "mhtml_preview")
        if (directory.exists()) {
            directory.deleteRecursively()
        }
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw IllegalStateException("The preview cache could not be created.")
        }

        val usedNames = mutableSetOf<String>()
        archive.resources.forEach { resource ->
            var name = resource.fileName
            var suffix = 1
            while (!usedNames.add(name.lowercase())) {
                val dot = name.lastIndexOf('.')
                name = if (dot > 0) {
                    name.substring(0, dot) + "_" + suffix + name.substring(dot)
                } else {
                    name + "_" + suffix
                }
                suffix += 1
            }

            resource.fileName = name
            val file = File(directory, name)
            file.writeBytes(resource.data)
            resource.cachedFile = file
        }

        val aliases = linkedMapOf<String, String>()
        val ambiguousAliases = mutableSetOf<String>()

        fun addAlias(alias: String?, target: String) {
            if (alias.isNullOrBlank()) return
            val key = normalize(alias)
            if (key.isBlank() || key in ambiguousAliases) return

            val previous = aliases[key]
            if (previous == null || previous == target) {
                aliases[key] = target
            } else {
                aliases.remove(key)
                ambiguousAliases.add(key)
            }
        }

        archive.resources.forEach { resource ->
            val target = resource.cachedFile?.toURI()?.toString() ?: return@forEach
            val location = resource.contentLocation
            addAlias(location, target)
            addAlias(resource.fileName, target)
            addAlias(resource.contentId?.trim()?.removePrefix("<")?.removeSuffix(">")?.let {
                "cid:" + it
            }, target)

            if (!location.isNullOrBlank()) {
                try {
                    val absolute = if (archive.htmlBaseLocation.isNullOrBlank()) {
                        URL(location).toExternalForm()
                    } else {
                        URL(URL(archive.htmlBaseLocation), location).toExternalForm()
                    }
                    addAlias(absolute, target)
                    val path = URI(absolute).path.orEmpty()
                    addAlias(path, target)
                    addAlias(path.removePrefix("/"), target)
                    addAlias(path.substringAfterLast('/'), target)
                } catch (_: Exception) {
                    addAlias(location.substringAfterLast('/'), target)
                }
            }
        }

        fun findLocalReference(reference: String): String? {
            val cleaned = reference.trim().trim('"', '\'')
            if (cleaned.isBlank() || cleaned.startsWith("data:", true) ||
                cleaned.startsWith("javascript:", true) ||
                cleaned.startsWith("http:", true) ||
                cleaned.startsWith("https:", true)
            ) {
                if (cleaned.startsWith("http:", true) || cleaned.startsWith("https:", true)) {
                    val absolute = try {
                        if (archive.htmlBaseLocation.isNullOrBlank()) cleaned
                        else URL(URL(archive.htmlBaseLocation), cleaned).toExternalForm()
                    } catch (_: Exception) {
                        cleaned
                    }
                    return aliases[normalize(absolute)] ?: aliases[normalize(cleaned)]
                }
                return null
            }

            aliases[normalize(cleaned)]?.let { return it }

            if (!archive.htmlBaseLocation.isNullOrBlank()) {
                try {
                    val absolute = URL(URL(archive.htmlBaseLocation), cleaned).toExternalForm()
                    aliases[normalize(absolute)]?.let { return it }
                } catch (_: Exception) {
                    // Keep unresolved references unchanged.
                }
            }

            val decoded = try {
                URLDecoder.decode(cleaned, "UTF-8")
            } catch (_: Exception) {
                cleaned
            }
            return aliases[normalize(decoded)]
        }

        val attributePattern = Regex("""(?is)(src|href|poster|background|data-src)\s*=\s*(["'])(.*?)\2""")
        var html = attributePattern.replace(archive.html) { match ->
            val local = findLocalReference(match.groupValues[3])
            if (local == null) match.value
            else match.groupValues[1] + "=" + match.groupValues[2] + local + match.groupValues[2]
        }

        val cssPattern = Regex("""(?i)url\(\s*(["']?)(.*?)\1\s*\)""")
        html = cssPattern.replace(html) { match ->
            val local = findLocalReference(match.groupValues[2])
            if (local == null) match.value
            else "url(" + match.groupValues[1] + local + match.groupValues[1] + ")"
        }

        archive.resources.filter { it.mimeType.equals("text/css", true) }.forEach { resource ->
            val file = resource.cachedFile ?: return@forEach
            val charset = charsetFrom(resource.contentType)
            val css = String(resource.data, charset)
            val rewritten = cssPattern.replace(css) { match ->
                val local = findLocalReference(match.groupValues[2])
                if (local == null) match.value
                else "url(" + match.groupValues[1] + local + match.groupValues[1] + ")"
            }
            file.writeText(rewritten, charset)
        }

        return PreparedArchive(html, archive.pageTitle, archive.resources, directory)
    }

    private fun normalize(value: String): String {
        return value.trim()
            .trim('"', '\'')
            .replace("&amp;", "&")
            .substringBefore("#")
            .substringBefore("?")
            .lowercase()
    }

    private fun charsetFrom(contentType: String): Charset {
        val match = Regex("(?i)charset\\s*=\\s*[\"']?([^;\"']+)").find(contentType)
        val name = match?.groupValues?.getOrNull(1)?.trim() ?: "UTF-8"
        return try {
            Charset.forName(name)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
    }
}
