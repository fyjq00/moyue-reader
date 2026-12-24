package com.moyue.reader.core.parser

import java.io.File
import java.io.FileInputStream

/**
 * Dispatches e-book parsing to [EpubBookParser] for `.epub` files or ZIP magic bytes (`PK\x03\x04`),
 * and defaults to [TxtBookParser] for plain text books.
 */
class CompositeBookParser(
    private val txtParser: TxtBookParser = TxtBookParser(),
    private val epubParser: EpubBookParser = EpubBookParser(),
) : BookParser {

    override fun parse(
        sourceFile: File,
        outputDir: File,
        customChapterRegex: String?,
    ): ParsedBookResult {
        val ext = sourceFile.extension.lowercase()
        if (ext in UNSUPPORTED_EXTENSIONS) {
            throw IllegalArgumentException("暂不支持 .$ext 格式，请选择 TXT 或 EPUB 电子书")
        }
        val parser: BookParser = if (isEpub(sourceFile)) {
            epubParser
        } else {
            if (hasKnownBinaryMagic(sourceFile)) {
                throw IllegalArgumentException("暂仅支持 TXT 与 EPUB 格式的电子书")
            }
            txtParser
        }
        return parser.parse(sourceFile, outputDir, customChapterRegex)
    }

    private fun isEpub(file: File): Boolean {
        if (file.extension.equals("epub", ignoreCase = true)) {
            return true
        }
        return hasZipMagicBytes(file)
    }

    private fun hasZipMagicBytes(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 4L) return false
        val header = ByteArray(4)
        FileInputStream(file).use { input ->
            val read = input.read(header)
            if (read < 4) return false
        }
        return header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
    }

    private fun hasKnownBinaryMagic(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 4L) return false
        val header = ByteArray(8)
        val read = FileInputStream(file).use { it.read(header) }
        if (read < 4) return false
        // %PDF
        if (header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x44.toByte() && header[3] == 0x46.toByte()
        ) return true
        // PNG
        if (read >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) return true
        // JPEG
        if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) return true
        // GIF8
        if (header[0] == 0x47.toByte() && header[1] == 0x49.toByte() &&
            header[2] == 0x46.toByte() && header[3] == 0x38.toByte()
        ) return true
        return false
    }

    private companion object {
        val UNSUPPORTED_EXTENSIONS = setOf(
            "pdf", "mobi", "azw", "azw3", "fb2", "djvu", "cbz", "cbr",
            "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg",
            "mp3", "wav", "flac", "aac", "mp4", "mkv", "avi", "mov",
            "apk", "exe", "dmg", "rar", "7z", "tar", "gz",
        )
    }
}
