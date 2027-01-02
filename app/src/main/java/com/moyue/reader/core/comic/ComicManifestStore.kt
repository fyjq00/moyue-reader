package com.moyue.reader.core.comic

import com.moyue.reader.domain.model.BookFormat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ComicManifestStore {

    fun write(file: File, manifest: ComicManifest) {
        val root = JSONObject().apply {
            put("version", manifest.version)
            put("format", manifest.format.name)
            put("title", manifest.title)
            put("author", manifest.author)
            if (!manifest.folderDocId.isNullOrBlank()) {
                put("folderDocId", manifest.folderDocId)
            }
            if (!manifest.parentFolderDocId.isNullOrBlank()) {
                put("parentFolderDocId", manifest.parentFolderDocId)
            }
            put(
                "sections",
                JSONArray().apply {
                    manifest.sections.forEach { sec ->
                        put(
                            JSONObject().apply {
                                put("index", sec.index)
                                put("title", sec.title)
                                put("startPageIndex", sec.startPageIndex)
                                put("pageCount", sec.pageCount)
                            },
                        )
                    }
                },
            )
            put(
                "pages",
                JSONArray().apply {
                    manifest.pages.forEach { page ->
                        put(
                            JSONObject().apply {
                                put("index", page.index)
                                put("locator", page.locator)
                                put("displayName", page.displayName)
                                put("sectionIndex", page.sectionIndex)
                                put("width", page.width)
                                put("height", page.height)
                            },
                        )
                    }
                },
            )
        }
        file.parentFile?.mkdirs()
        file.writeText(root.toString(), Charsets.UTF_8)
    }

    fun read(file: File): ComicManifest {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val formatName = root.optString("format", BookFormat.CBZ.name)
        val format = BookFormat.entries.firstOrNull { it.name == formatName } ?: BookFormat.CBZ
        val title = root.optString("title", "未命名漫画")
        val author = root.optString("author", "未知作者")

        val sectionsArr = root.optJSONArray("sections") ?: JSONArray()
        val sections = ArrayList<ComicSection>(sectionsArr.length())
        for (i in 0 until sectionsArr.length()) {
            val obj = sectionsArr.getJSONObject(i)
            sections.add(
                ComicSection(
                    index = obj.optInt("index", i),
                    title = obj.optString("title", "第 ${i + 1} 话"),
                    startPageIndex = obj.optInt("startPageIndex", 0),
                    pageCount = obj.optInt("pageCount", 0),
                ),
            )
        }

        val pagesArr = root.optJSONArray("pages") ?: JSONArray()
        val pages = ArrayList<ComicPageEntry>(pagesArr.length())
        for (i in 0 until pagesArr.length()) {
            val obj = pagesArr.getJSONObject(i)
            pages.add(
                ComicPageEntry(
                    index = obj.optInt("index", i),
                    locator = obj.optString("locator", ""),
                    displayName = obj.optString("displayName", "${i + 1}"),
                    sectionIndex = obj.optInt("sectionIndex", 0),
                    width = obj.optInt("width", 0),
                    height = obj.optInt("height", 0),
                ),
            )
        }

        return ComicManifest(
            version = root.optInt("version", ComicManifest.MANIFEST_VERSION),
            format = format,
            title = title,
            author = author,
            pages = pages,
            sections = sections,
            folderDocId = root.optString("folderDocId", "").takeIf { it.isNotBlank() },
            parentFolderDocId = root.optString("parentFolderDocId", "").takeIf { it.isNotBlank() },
        )
    }
}
