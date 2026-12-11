package com.abyss.tools.core.preview.route

/** 扩展名 → 格式族。扩展名是三级路由里优先级最低（20）的证据。 */
enum class FormatFamily(val key: String) {
    Text("text"),
    Code("code"),
    Markdown("markdown"),
    Json("json"),
    Xml("xml"),
    Yaml("yaml"),
    Csv("csv"),
    Html("html"),
    Pdf("pdf"),
    Xlsx("xlsx"),
    Docx("docx"),
    Pptx("pptx"),
    Image("image"),
    Svg("svg"),
    Media("media"),
    Epub("epub"),
    Archive("archive"),
    Apk("apk"),
    Font("font"),
    Binary("binary"),
}

object ExtensionTable {

    private val map: Map<String, FormatFamily> = buildMap {
        // 文本与文档
        for (ext in listOf("txt", "log", "md", "markdown", "text", "nfo")) put(ext, FormatFamily.Text)
        for (ext in listOf("md", "markdown", "mdown", "mkd")) put(ext, FormatFamily.Markdown)
        for (ext in listOf("json", "json5", "jsonl", "geojson", "har")) put(ext, FormatFamily.Json)
        for (ext in listOf("xml", "plist", "svg", "xsl", "xsd", "rss", "atom", "kml")) put(ext, FormatFamily.Xml)
        put("svg", FormatFamily.Svg)
        for (ext in listOf("yml", "yaml")) put(ext, FormatFamily.Yaml)
        for (ext in listOf("csv", "tsv")) put(ext, FormatFamily.Csv)
        for (ext in listOf("html", "htm", "xhtml")) put(ext, FormatFamily.Html)
        put("pdf", FormatFamily.Pdf)

        // Office
        for (ext in listOf("xlsx", "xlsm", "xlsb", "xls")) put(ext, FormatFamily.Xlsx)
        for (ext in listOf("docx", "doc", "rtf")) put(ext, FormatFamily.Docx)
        for (ext in listOf("pptx", "ppt")) put(ext, FormatFamily.Pptx)

        // 图片
        for (ext in listOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif", "ico", "jp2")) {
            put(ext, FormatFamily.Image)
        }

        // 媒体
        for (ext in listOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus", "mid", "midi")) {
            put(ext, FormatFamily.Media)
        }
        for (ext in listOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")) put(ext, FormatFamily.Media)

        // 容器
        for (ext in listOf("zip", "jar", "war", "apkz")) put(ext, FormatFamily.Archive)
        put("apk", FormatFamily.Apk)
        put("epub", FormatFamily.Epub)
        for (ext in listOf("tar", "gz", "tgz", "bz2", "xz", "7z", "rar")) put(ext, FormatFamily.Archive)

        // 字体
        for (ext in listOf("ttf", "otf", "ttc", "woff", "woff2")) put(ext, FormatFamily.Font)

        // 代码（顺序很重要：放在文本之后覆盖）
        val codeExt = listOf(
            "kt", "kts", "java", "c", "h", "cpp", "cc", "cxx", "hpp", "cs", "py", "js",
            "mjs", "cjs", "ts", "tsx", "jsx", "go", "rs", "swift", "dart", "sql", "sh",
            "bash", "zsh", "fish", "groovy", "scala", "clj", "lua", "pl", "rb", "php",
            "ini", "cfg", "conf", "properties", "toml", "gradle", "pro", "xml", "html",
            "css", "scss", "less", "vue", "svelte", "makefile", "mk", "dockerfile",
            "tex", "sty", "cls", "asm", "s", "bat", "ps1", "vim", "el", "lisp", "r",
            "jl", "ex", "exs", "erl", "hrl", "hs", "ml", "mli", "fs", "fsx", "vb",
        )
        for (ext in codeExt) put(ext, FormatFamily.Code)
        // 代码覆盖后重新钉死文档族（xml/html 必须走结构化渲染）
        put("xml", FormatFamily.Xml)
        put("html", FormatFamily.Html)
        put("htm", FormatFamily.Html)
    }

    fun extensionOf(fileName: String?): String? {
        if (fileName.isNullOrBlank()) return null
        val name = fileName.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        return name.substring(dot + 1).lowercase()
    }

    fun familyOf(fileName: String?): FormatFamily? = map[extensionOf(fileName)]

    fun familyOfExtension(ext: String?): FormatFamily? = ext?.let { map[it.lowercase()] }

    /** 是否是已知的「代码」扩展名（用于大文件关闭高亮等判定）。 */
    fun isCode(fileName: String?): Boolean = familyOf(fileName) == FormatFamily.Code

    /** 语言推断：扩展名 → 语言 key（null = 纯文本三色兜底）。 */
    fun languageOf(fileName: String?): String? {
        val ext = extensionOf(fileName) ?: return null
        return when (ext) {
            "kt", "kts" -> "kotlin"
            "java" -> "java"
            "c", "h" -> "c"
            "cpp", "cc", "cxx", "hpp" -> "cpp"
            "cs" -> "csharp"
            "py" -> "python"
            "js", "mjs", "cjs" -> "javascript"
            "ts", "tsx" -> "typescript"
            "jsx" -> "javascript"
            "go" -> "go"
            "rs" -> "rust"
            "swift" -> "swift"
            "dart" -> "dart"
            "sql" -> "sql"
            "sh", "bash", "zsh", "fish" -> "shell"
            "groovy", "gradle" -> "groovy"
            "scala" -> "scala"
            "clj", "cljs" -> "clojure"
            "lua" -> "lua"
            "rb" -> "ruby"
            "php" -> "php"
            "ini", "cfg", "conf", "properties" -> "ini"
            "toml" -> "ini"
            "json", "json5", "jsonl" -> "json"
            "yml", "yaml" -> "yaml"
            "xml", "svg", "plist", "xsl", "xsd" -> "xml"
            "html", "htm", "xhtml", "vue" -> "html"
            "css", "scss", "less" -> "css"
            "makefile", "mk" -> "makefile"
            "dockerfile" -> "dockerfile"
            "md", "markdown" -> "markdown"
            "tex", "sty", "cls" -> "latex"
            "r" -> "r"
            "jl" -> "julia"
            "ex", "exs" -> "elixir"
            "erl", "hrl" -> "erlang"
            "hs" -> "haskell"
            "ml", "mli" -> "ocaml"
            "fs", "fsx" -> "fsharp"
            "vb" -> "vb"
            "asm", "s" -> "asm"
            "bat", "ps1" -> "shell"
            "vim" -> "vim"
            else -> null
        }
    }
}
