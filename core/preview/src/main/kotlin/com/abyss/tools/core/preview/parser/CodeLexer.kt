package com.abyss.tools.core.preview.parser

/**
 * N-FPV-004 · 代码高亮分词器（自研，零依赖）。
 *
 * 设计目标不是「编译级精确」，而是「阅读级可用」：关键字 / 类型 / 字符串 /
 * 数字 / 注释 / 函数调用六类 token，足以让代码在深色玻璃上可读。
 *
 * 语言覆盖 28 种（关键字表内置，grammar 编译进 dex，零 assets、零网络）；
 * 未覆盖语言走通用三色兜底（注释 / 字符串 / 数字）。
 *
 * 逐行输出：[lex] 返回的每个 List 对应源文件一行，UI 层直接按行渲染，
 * 避免大文件一次性构建超大 AnnotatedString。
 */
enum class TokenType { Keyword, Type, String, Number, Comment, Function, Identifier, Plain }

data class Token(val type: TokenType, val text: String)

data class LangDef(
    val key: String,
    val keywords: Set<String>,
    val types: Set<String>,
    val lineComments: List<String>,
    val blockStart: String?,
    val blockEnd: String?,
    val stringChars: List<Char>,
    val hashComment: Boolean = false,
)

object CodeLexer {

    const val FALLBACK = "plain"

    private val languages: Map<String, LangDef> = buildMap {
        fun def(
            key: String,
            keywords: String,
            types: String = "",
            line: List<String> = listOf("//"),
            block: Pair<String, String>? = "/*" to "*/",
            strings: List<Char> = listOf('"', '\''),
            hash: Boolean = false,
        ) {
            put(
                key,
                LangDef(
                    key = key,
                    keywords = keywords.split(' ').filter { it.isNotBlank() }.toSet(),
                    types = types.split(' ').filter { it.isNotBlank() }.toSet(),
                    lineComments = line,
                    blockStart = block?.first,
                    blockEnd = block?.second,
                    stringChars = strings,
                    hashComment = hash,
                ),
            )
        }

        def(
            "kotlin",
            "package import class object interface fun val var if else when for while do return break " +
                "continue try catch finally throw null true false is as in out private public internal protected " +
                "override open abstract sealed data enum companion constructor init this super typealias " +
                "suspend inline operator infix vararg crossinline noinline reified where by get set",
            "Int Long String Boolean Double Float Char Byte Short List Map Set Any Unit Nothing Array " +
                "MutableList MutableList HashMap ArrayList Sequence Flow Deferred CoroutineScope",
        )
        def(
            "java",
            "package import class interface enum extends implements public private protected static final " +
                "void int long double float char byte short boolean if else for while do return break " +
                "continue try catch finally throw new this super null true false instanceof abstract native " +
                "strictfp transient volatile synchronized switch case default assert var record sealed permits",
            "String Integer Long Double Float Character Byte Short Boolean Object List Map Set ArrayList " +
                "HashMap Optional Stream Thread Exception RuntimeException",
        )
        def(
            "c",
            "auto break case char const continue default do double else enum extern float for goto if " +
                "inline int long register restrict return short signed sizeof static struct switch typedef " +
                "union unsigned void volatile while _Bool _Complex _Imaginary NULL",
            "size_t ssize_t int8_t int16_t int32_t int64_t uint8_t uint16_t uint32_t uint64_t FILE",
        )
        def(
            "cpp",
            "alignas alignof and auto break case catch class const consteval constexpr constinit " +
                "const_cast continue co_await co_return co_yield decltype default delete do double " +
                "dynamic_cast else enum explicit export extern false float for friend goto if inline int " +
                "long mutable namespace new noexcept not nullptr operator or private protected public " +
                "register reinterpret_cast requires return short signed sizeof static static_assert " +
                "static_cast struct switch template this thread_local throw true try typedef typeid " +
                "typename union unsigned using virtual void volatile wchar_t while xor",
            "string vector map set unordered_map unordered_set unique_ptr shared_ptr ostream istream " +
                "size_t ssize_t std",
        )
        def(
            "csharp",
            "abstract as base bool break byte case catch char checked class const continue decimal default " +
                "delegate do double else enum event explicit extern false finally fixed float for foreach " +
                "goto if implicit in int interface internal is lock long namespace new null object operator " +
                "out override params private protected public readonly ref return sbyte sealed short sizeof " +
                "stackalloc static string struct switch this throw true try typeof uint ulong unchecked " +
                "unsafe ushort using virtual void volatile while",
            "String Int32 Int64 Boolean Double Single Object List Dictionary Task IEnumerable",
        )
        def(
            "python",
            "False None True and as assert async await break class continue def del elif else except " +
                "finally for from global if import in is lambda nonlocal not or pass raise return try " +
                "while with yield match case",
            "int float str bool list dict tuple set bytes bytearray object self cls",
            line = listOf("#"),
            block = null,
            strings = listOf('"', '\''),
            hash = true,
        )
        def(
            "javascript",
            "break case catch class const continue debugger default delete do else export extends finally " +
                "for function if import in instanceof let new return super switch this throw try typeof var " +
                "void while with yield async await of from null undefined true false static get set",
            "Object Array String Number Boolean Promise Map Set Symbol JSON Math Date",
        )
        def(
            "typescript",
            "break case catch class const continue debugger declare default delete do else enum export " +
                "extends finally for function if implements import in instanceof interface let module " +
                "namespace new readonly return super switch this throw try type typeof var while with yield " +
                "async await of from null undefined true false static get set abstract as satisfies keyof",
            "string number boolean any unknown never void object Array Promise Map Set Record Partial",
        )
        def(
            "go",
            "break case chan const continue default defer else fallthrough for func go goto if import " +
                "interface map package range return select struct switch type var nil true false iota",
            "string int int8 int16 int32 int64 uint uint8 uint16 uint32 uint64 float32 float64 bool byte " +
                "rune error chan map",
        )
        def(
            "rust",
            "as async await break const continue crate dyn else enum extern false fn for if impl in let " +
                "loop match mod move mut pub ref return self Self static struct super trait true type unsafe " +
                "use where while dyn",
            "String str Vec Option Result Box Rc Arc HashMap HashSet i8 i16 i32 i64 u8 u16 u32 u64 f32 f64 bool",
        )
        def(
            "swift",
            "associatedtype class deinit enum extension fileprivate func import init inout internal let " +
                "open operator private protocol public rethrows self Self static struct subscript super " +
                "throw throws try typealias var weak where guard defer repeat catch is as nil true false",
            "String Int Double Float Bool Character Array Dictionary Set Optional Void",
        )
        def(
            "dart",
            "abstract as assert async await base class const continue covariant default deferred do dynamic " +
                "else enum export extends extension external factory false final finally for Function get hide " +
                "if implements import in interface is late library mixin new null on operator part required " +
                "rethrow return set show static super switch sync this throw true try typedef var void while with yield",
            "String int double bool List Map Set Object Future Stream",
        )
        def(
            "sql",
            "select from where insert into values update set delete create table drop alter add primary key " +
                "foreign references join left right inner outer on group by order having limit offset union " +
                "all distinct as and or not null default index view begin commit rollback primary key",
            "INTEGER TEXT REAL BLOB VARCHAR CHAR INT BIGINT BOOLEAN DATE TIMESTAMP NUMERIC",
            line = listOf("--"),
            block = "/*" to "*/",
        )
        def(
            "shell",
            "if then else elif fi for while do done case esac function in select until time coproc return " +
                "exit local export readonly declare unset source alias set trap shift break continue",
            "echo printf read cd ls grep awk sed cat chmod curl wget",
            line = listOf("#"),
            block = null,
            strings = listOf('"', '\''),
            hash = true,
        )
        def(
            "groovy",
            "abstract as assert boolean break byte case catch char class const continue def default do " +
                "double else enum extends final finally float for goto if implements import in instanceof int " +
                "interface long native new package private protected public return short static strictfp super " +
                "switch synchronized this throw throws transient try void volatile while",
            "String Object List Map def var",
        )
        def(
            "scala",
            "abstract case catch class def do else extends false final finally for forSome if implicit " +
                "import lazy match new null object override package private protected return sealed super " +
                "throw trait true try type val var while with yield",
            "String Int Long Boolean Double Float Any Option List Map Set Unit",
        )
        def(
            "clojure",
            "def defn defmacro let fn if do loop recur when cond case ns require import quote var",
            "",
            line = listOf(";"),
            block = null,
            strings = listOf('"'),
        )
        def(
            "json",
            "",
            "",
            line = emptyList(),
            block = null,
            strings = listOf('"'),
        )
        def(
            "yaml",
            "true false null yes no on off",
            "",
            line = listOf("#"),
            block = null,
            strings = listOf('"', '\''),
            hash = true,
        )
        def(
            "xml",
            "",
            "",
            line = emptyList(),
            block = "<!--" to "-->",
            strings = listOf('"', '\''),
        )
        def(
            "html",
            "html head body div span p a img ul li table tr td th script style link meta title h1 h2 h3",
            "",
            line = emptyList(),
            block = "<!--" to "-->",
            strings = listOf('"', '\''),
        )
        def(
            "css",
            "",
            "",
            line = emptyList(),
            block = "/*" to "*/",
            strings = listOf('"', '\''),
        )
        def(
            "ini",
            "true false",
            "",
            line = listOf(";", "#"),
            block = null,
            strings = listOf('"'),
            hash = true,
        )
        def(
            "makefile",
            "include define endef ifdef ifndef ifeq ifneq else endif export unexport override",
            "",
            line = listOf("#"),
            block = null,
            strings = listOf('"', '\''),
            hash = true,
        )
        def(
            "dockerfile",
            "FROM RUN CMD COPY ADD ENTRYPOINT ENV EXPOSE WORKDIR USER VOLUME LABEL ARG ONBUILD " +
                "STOPSIGNAL HEALTHCHECK SHELL MAINTAINER AS",
            "",
            line = listOf("#"),
            block = null,
            strings = listOf('"', '\''),
            hash = true,
        )
        def(
            "markdown",
            "",
            "",
            line = emptyList(),
            block = null,
            strings = listOf('`'),
        )
        def(
            "latex",
            "documentclass usepackage begin end section subsection subsection paragraph label ref " +
                "cite item textbf textit frac sqrt sum int",
            "",
            line = listOf("%"),
            block = null,
            strings = listOf(),
        )
        def(
            "ruby",
            "alias begin break case class def defined? do else elsif end ensure for if in module next " +
                "not or redo rescue retry return self super then undef unless until when while yield require",
            "String Integer Float Array Hash Object",
            line = listOf("#"),
            block = null,
            strings = listOf('"', '\''),
            hash = true,
        )
        def(
            "php",
            "abstract and array as break callable case catch class clone const continue declare default do " +
                "echo else elseif empty enddeclare endfor endforeach endif endswitch endwhile enum extends " +
                "final finally fn for foreach function global goto if implements include include_once " +
                "instanceof insteadof interface isset list match namespace new or print private protected " +
                "public readonly require require_once return static switch throw trait try unset use var while xor yield",
            "String Int Float Bool Array Object",
        )
        def(
            "lua",
            "and break do else elseif end false for function goto if in local nil not or repeat return then " +
                "true until while",
            "string number table boolean",
            line = listOf("--"),
            block = "--[[" to "]]",
            strings = listOf('"', '\''),
        )
    }

    fun languageOf(fileName: String?): String? {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase() ?: return null
        return when (ext) {
            "kt", "kts" -> "kotlin"
            "java" -> "java"
            "c", "h" -> "c"
            "cpp", "cc", "cxx", "hpp" -> "cpp"
            "cs" -> "csharp"
            "py" -> "python"
            "js", "mjs", "cjs" -> "javascript"
            "ts", "tsx" -> "typescript"
            "go" -> "go"
            "rs" -> "rust"
            "swift" -> "swift"
            "dart" -> "dart"
            "sql" -> "sql"
            "sh", "bash", "zsh" -> "shell"
            "groovy", "gradle" -> "groovy"
            "scala" -> "scala"
            "clj", "cljs" -> "clojure"
            "json", "json5", "jsonl" -> "json"
            "yml", "yaml" -> "yaml"
            "xml", "svg", "plist" -> "xml"
            "html", "htm", "xhtml", "vue" -> "html"
            "css", "scss", "less" -> "css"
            "ini", "cfg", "conf", "properties", "toml" -> "ini"
            "makefile", "mk" -> "makefile"
            "dockerfile" -> "dockerfile"
            "md", "markdown" -> "markdown"
            "tex", "sty", "cls" -> "latex"
            "rb" -> "ruby"
            "php" -> "php"
            "lua" -> "lua"
            else -> null
        }
    }

    /** 逐行分词：返回行数与输入行数一致（空行为空列表）。 */
    fun lex(text: String, language: String?): List<List<Token>> {
        val def = languages[language] ?: fallbackDef()
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = ArrayList<List<Token>>(lines.size)
        var inBlock = false
        for (line in lines) {
            val result = ArrayList<Token>()
            var i = 0
            val n = line.length
            while (i < n) {
                if (inBlock) {
                    val end = def.blockEnd?.let { line.indexOf(it, i) } ?: -1
                    if (end < 0) {
                        result.add(Token(TokenType.Comment, line.substring(i)))
                        i = n
                    } else {
                        result.add(Token(TokenType.Comment, line.substring(i, end + def.blockEnd!!.length)))
                        i = end + def.blockEnd!!.length
                        inBlock = false
                    }
                    continue
                }
                // 块注释起始
                if (def.blockStart != null && line.startsWith(def.blockStart, i)) {
                    inBlock = true
                    continue
                }
                // 行注释
                val lc = def.lineComments.firstOrNull { line.startsWith(it, i) }
                if (lc != null || (def.hashComment && line[i] == '#')) {
                    result.add(Token(TokenType.Comment, line.substring(i)))
                    break
                }
                // 字符串
                if (line[i] in def.stringChars) {
                    val quote = line[i]
                    val start = i
                    i++
                    while (i < n) {
                        if (line[i] == '\\') {
                            i += 2
                            continue
                        }
                        if (line[i] == quote) {
                            i++
                            break
                        }
                        i++
                    }
                    result.add(Token(TokenType.String, line.substring(start, minOf(i, n))))
                    continue
                }
                // 数字
                if (line[i].isDigit()) {
                    val start = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '.' ||
                            line[i] == '_' || ((line[i] == '+' || line[i] == '-') &&
                            (line[i - 1] == 'e' || line[i - 1] == 'E')))) {
                        i++
                    }
                    result.add(Token(TokenType.Number, line.substring(start, i)))
                    continue
                }
                // 标识符 / 关键字 / 类型 / 函数
                if (line[i].isLetter() || line[i] == '_' || line[i] == '$') {
                    val start = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '_' || line[i] == '$')) i++
                    val word = line.substring(start, i)
                    var j = i
                    while (j < n && line[j] == ' ') j++
                    val isCall = j < n && line[j] == '('
                    val type = when {
                        word in def.keywords -> TokenType.Keyword
                        word in def.types -> TokenType.Type
                        isCall -> TokenType.Function
                        else -> TokenType.Identifier
                    }
                    result.add(Token(type, word))
                    continue
                }
                // 其余：连续空白/标点合并，减少 token 数
                val start = i
                i++
                while (i < n && !line[i].isLetterOrDigit() && line[i] != '_' && line[i] != '$' &&
                    line[i] != '"' && line[i] != '\'' && line[i] != '`' &&
                    !def.lineComments.any { line.startsWith(it, i) } &&
                    !(def.hashComment && line[i] == '#')
                ) {
                    i++
                }
                result.add(Token(TokenType.Plain, line.substring(start, i)))
            }
            out.add(result)
        }
        return out
    }

    private fun fallbackDef() = LangDef(
        key = FALLBACK,
        keywords = emptySet(),
        types = emptySet(),
        lineComments = listOf("//"),
        blockStart = "/*",
        blockEnd = "*/",
        stringChars = listOf('"', '\''),
        hashComment = true,
    )
}
