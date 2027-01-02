package com.moyue.reader.data.local

import android.content.Context
import android.content.SharedPreferences
import com.moyue.reader.domain.model.BookshelfLayoutMode
import com.moyue.reader.domain.model.ComicReadingMode
import com.moyue.reader.domain.model.ComicScaleType
import com.moyue.reader.domain.model.ReaderSettings
import com.moyue.reader.domain.model.ReaderTheme
import com.moyue.reader.domain.model.ReadingMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ReaderPreferencesStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val lock = Any()
    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    val currentSettings: ReaderSettings
        get() = _settings.value

    fun setFontSize(fontSizeSp: Float) {
        update { it.copy(fontSizeSp = fontSizeSp.coerceIn(12f, 36f)) }
    }

    fun setLineHeightMultiplier(multiplier: Float) {
        update { it.copy(lineHeightMultiplier = multiplier.coerceIn(1.2f, 2.4f)) }
    }

    fun setParagraphSpacing(spacingDp: Float) {
        update { it.copy(paragraphSpacingDp = spacingDp.coerceIn(0f, 32f)) }
    }

    fun setHorizontalPadding(paddingDp: Float) {
        update { it.copy(horizontalPaddingDp = paddingDp.coerceIn(8f, 40f)) }
    }

    fun setFirstLineIndent(enabled: Boolean) {
        update { it.copy(firstLineIndent = enabled) }
    }

    fun setTheme(theme: ReaderTheme) {
        update { it.copy(theme = theme) }
    }

    fun setReadingMode(mode: ReadingMode) {
        update { it.copy(readingMode = mode) }
    }

    fun setConvertToSimplified(enabled: Boolean) {
        update { it.copy(convertToSimplified = enabled) }
    }

    fun setCrossScriptSearch(enabled: Boolean) {
        update { it.copy(crossScriptSearch = enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        update { it.copy(keepScreenOn = enabled) }
    }

    fun setBookshelfLayoutMode(mode: BookshelfLayoutMode) {
        update { it.copy(bookshelfLayoutMode = mode) }
    }

    fun setComicReadingMode(mode: ComicReadingMode) {
        update { it.copy(comicReadingMode = mode) }
    }

    fun setComicAutoTrimMargins(enabled: Boolean) {
        update { it.copy(comicAutoTrimMargins = enabled) }
    }

    fun setComicSplitSpreads(enabled: Boolean) {
        update { it.copy(comicSplitSpreads = enabled) }
    }

    fun setComicVolumeKeyPaging(enabled: Boolean) {
        update { it.copy(comicVolumeKeyPaging = enabled) }
    }

    fun setComicDarkBackground(enabled: Boolean) {
        update { it.copy(comicDarkBackground = enabled) }
    }

    fun setComicScaleType(scaleType: ComicScaleType) {
        update { it.copy(comicScaleType = scaleType) }
    }

    fun setPackComicFolderToCbz(enabled: Boolean) {
        update { it.copy(packComicFolderToCbz = enabled) }
    }

    fun update(transform: (ReaderSettings) -> ReaderSettings) {
        synchronized(lock) {
            val updated = transform(_settings.value)
            saveSettings(updated)
            _settings.value = updated
        }
    }

    fun resetToDefaults() {
        update { ReaderSettings() }
    }

    private fun loadSettings(): ReaderSettings {
        val defaults = ReaderSettings()
        val themeName = prefs.getString(KEY_THEME, defaults.theme.name)
        val theme = themeName?.let { name ->
            ReaderTheme.entries.firstOrNull { it.name == name }
        } ?: defaults.theme

        val readingModeName = prefs.getString(KEY_READING_MODE, defaults.readingMode.name)
        val readingMode = readingModeName?.let { name ->
            ReadingMode.entries.firstOrNull { it.name == name }
        } ?: defaults.readingMode

        val layoutModeName = prefs.getString(
            KEY_BOOKSHELF_LAYOUT_MODE,
            defaults.bookshelfLayoutMode.name,
        )
        val layoutMode = layoutModeName?.let { name ->
            BookshelfLayoutMode.entries.firstOrNull { it.name == name }
        } ?: defaults.bookshelfLayoutMode

        val comicModeName = prefs.getString(KEY_COMIC_READING_MODE, defaults.comicReadingMode.name)
        val comicMode = comicModeName?.let { name ->
            ComicReadingMode.entries.firstOrNull { it.name == name }
        } ?: defaults.comicReadingMode

        val comicScaleName = prefs.getString(KEY_COMIC_SCALE_TYPE, defaults.comicScaleType.name)
        val comicScale = comicScaleName?.let { name ->
            ComicScaleType.entries.firstOrNull { it.name == name }
        } ?: defaults.comicScaleType

        return ReaderSettings(
            fontSizeSp = prefs.getFloat(KEY_FONT_SIZE_SP, defaults.fontSizeSp),
            lineHeightMultiplier = prefs.getFloat(
                KEY_LINE_HEIGHT_MULTIPLIER,
                defaults.lineHeightMultiplier,
            ),
            paragraphSpacingDp = prefs.getFloat(
                KEY_PARAGRAPH_SPACING_DP,
                defaults.paragraphSpacingDp,
            ),
            horizontalPaddingDp = prefs.getFloat(
                KEY_HORIZONTAL_PADDING_DP,
                defaults.horizontalPaddingDp,
            ),
            firstLineIndent = prefs.getBoolean(KEY_FIRST_LINE_INDENT, defaults.firstLineIndent),
            theme = theme,
            readingMode = readingMode,
            convertToSimplified = prefs.getBoolean(
                KEY_CONVERT_TO_SIMPLIFIED,
                defaults.convertToSimplified,
            ),
            crossScriptSearch = prefs.getBoolean(
                KEY_CROSS_SCRIPT_SEARCH,
                defaults.crossScriptSearch,
            ),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, defaults.keepScreenOn),
            bookshelfLayoutMode = layoutMode,
            comicReadingMode = comicMode,
            comicAutoTrimMargins = prefs.getBoolean(
                KEY_COMIC_AUTO_TRIM_MARGINS,
                defaults.comicAutoTrimMargins,
            ),
            comicSplitSpreads = prefs.getBoolean(
                KEY_COMIC_SPLIT_SPREADS,
                defaults.comicSplitSpreads,
            ),
            comicVolumeKeyPaging = prefs.getBoolean(
                KEY_COMIC_VOLUME_KEY_PAGING,
                defaults.comicVolumeKeyPaging,
            ),
            comicDarkBackground = prefs.getBoolean(
                KEY_COMIC_DARK_BACKGROUND,
                defaults.comicDarkBackground,
            ),
            comicScaleType = comicScale,
            packComicFolderToCbz = prefs.getBoolean(
                KEY_PACK_COMIC_FOLDER_TO_CBZ,
                defaults.packComicFolderToCbz,
            ),
        )
    }

    private fun saveSettings(settings: ReaderSettings) {
        prefs.edit()
            .putFloat(KEY_FONT_SIZE_SP, settings.fontSizeSp)
            .putFloat(KEY_LINE_HEIGHT_MULTIPLIER, settings.lineHeightMultiplier)
            .putFloat(KEY_PARAGRAPH_SPACING_DP, settings.paragraphSpacingDp)
            .putFloat(KEY_HORIZONTAL_PADDING_DP, settings.horizontalPaddingDp)
            .putBoolean(KEY_FIRST_LINE_INDENT, settings.firstLineIndent)
            .putString(KEY_THEME, settings.theme.name)
            .putString(KEY_READING_MODE, settings.readingMode.name)
            .putBoolean(KEY_CONVERT_TO_SIMPLIFIED, settings.convertToSimplified)
            .putBoolean(KEY_CROSS_SCRIPT_SEARCH, settings.crossScriptSearch)
            .putBoolean(KEY_KEEP_SCREEN_ON, settings.keepScreenOn)
            .putString(KEY_BOOKSHELF_LAYOUT_MODE, settings.bookshelfLayoutMode.name)
            .putString(KEY_COMIC_READING_MODE, settings.comicReadingMode.name)
            .putBoolean(KEY_COMIC_AUTO_TRIM_MARGINS, settings.comicAutoTrimMargins)
            .putBoolean(KEY_COMIC_SPLIT_SPREADS, settings.comicSplitSpreads)
            .putBoolean(KEY_COMIC_VOLUME_KEY_PAGING, settings.comicVolumeKeyPaging)
            .putBoolean(KEY_COMIC_DARK_BACKGROUND, settings.comicDarkBackground)
            .putString(KEY_COMIC_SCALE_TYPE, settings.comicScaleType.name)
            .putBoolean(KEY_PACK_COMIC_FOLDER_TO_CBZ, settings.packComicFolderToCbz)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "moyue_reader_settings"

        private const val KEY_FONT_SIZE_SP = "font_size_sp"
        private const val KEY_LINE_HEIGHT_MULTIPLIER = "line_height_multiplier"
        private const val KEY_PARAGRAPH_SPACING_DP = "paragraph_spacing_dp"
        private const val KEY_HORIZONTAL_PADDING_DP = "horizontal_padding_dp"
        private const val KEY_FIRST_LINE_INDENT = "first_line_indent"
        private const val KEY_THEME = "theme"
        private const val KEY_READING_MODE = "reading_mode"
        private const val KEY_CONVERT_TO_SIMPLIFIED = "convert_to_simplified"
        private const val KEY_CROSS_SCRIPT_SEARCH = "cross_script_search"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_BOOKSHELF_LAYOUT_MODE = "bookshelf_layout_mode"
        private const val KEY_COMIC_READING_MODE = "comic_reading_mode"
        private const val KEY_COMIC_AUTO_TRIM_MARGINS = "comic_auto_trim_margins"
        private const val KEY_COMIC_SPLIT_SPREADS = "comic_split_spreads"
        private const val KEY_COMIC_VOLUME_KEY_PAGING = "comic_volume_key_paging"
        private const val KEY_COMIC_DARK_BACKGROUND = "comic_dark_background"
        private const val KEY_COMIC_SCALE_TYPE = "comic_scale_type"
        private const val KEY_PACK_COMIC_FOLDER_TO_CBZ = "pack_comic_folder_to_cbz"
    }
}
