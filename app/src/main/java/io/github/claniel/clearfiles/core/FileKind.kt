package io.github.claniel.clearfiles.core

/** What a file is, decided by its extension. Used for icons, thumbnails and picking a viewer. */
enum class FileKind {
    FOLDER, IMAGE, VIDEO, AUDIO, PDF, TEXT, ARCHIVE, APK, DOCUMENT, SPREADSHEET, PRESENTATION, OTHER;

    companion object {
        private val byExtension: Map<String, FileKind> = buildMap {
            listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "ico")
                .forEach { put(it, IMAGE) }
            listOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts", "wmv", "flv")
                .forEach { put(it, VIDEO) }
            listOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "wma", "amr", "mid", "midi")
                .forEach { put(it, AUDIO) }
            put("pdf", PDF)
            listOf(
                "txt", "md", "markdown", "log", "csv", "tsv", "json", "xml", "html", "htm", "css", "js", "mjs",
                "tsx", "jsx", "kt", "kts", "java", "py", "rb", "go", "rs", "c", "h", "cpp", "hpp", "cc",
                "cs", "swift", "php", "sh", "bash", "zsh", "bat", "ps1", "yml", "yaml", "toml", "ini", "cfg",
                "conf", "properties", "gradle", "sql", "srt", "vtt", "ass", "lrc", "nfo", "rtf", "tex", "gitignore",
                "env", "lua", "dart", "vue", "svelte", "scss", "less", "diff", "patch",
            ).forEach { put(it, TEXT) }
            listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst").forEach { put(it, ARCHIVE) }
            listOf("apk", "apks", "xapk", "apkm").forEach { put(it, APK) }
            listOf("doc", "docx", "odt", "epub", "pages").forEach { put(it, DOCUMENT) }
            listOf("xls", "xlsx", "ods", "numbers").forEach { put(it, SPREADSHEET) }
            listOf("ppt", "pptx", "odp", "key").forEach { put(it, PRESENTATION) }
        }

        fun of(name: String): FileKind = byExtension[extensionOf(name)] ?: OTHER
    }
}

/** True for kinds that open in the app (old document formats then explain that they can't). */
val FileKind.hasBuiltInViewer: Boolean
    get() = this != FileKind.FOLDER && this != FileKind.ARCHIVE && this != FileKind.APK && this != FileKind.OTHER

/** True when a picture can be drawn for the file (photo or video frame). */
val FileKind.hasThumbnail: Boolean
    get() = this == FileKind.IMAGE || this == FileKind.VIDEO
