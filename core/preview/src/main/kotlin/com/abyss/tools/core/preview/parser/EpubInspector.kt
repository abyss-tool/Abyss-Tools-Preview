package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.CorruptException
import com.abyss.tools.core.preview.contract.TreeNode
import java.io.File

/**
 * N-FPV-006 · EPUB 书籍信息巡检（只读，不解包）。
 *
 * 读取三样东西：container.xml → OPF 元数据与 spine →（可选）toc.ncx 章节名。
 * 章节内容本身由压缩包嵌套预览按需打开（复用 HTML 沙箱渲染），这里只产出
 * 「书名 / 作者 / 章节清单」的结构化视图。
 */
object EpubInspector {

    data class Chapter(val href: String, val label: String?)

    data class Book(
        val title: String?,
        val author: String?,
        val chapters: List<Chapter>,
    )

    fun inspect(file: File, inspector: ArchiveInspector): Book {
        val containerBytes = inspector.readEntry(file, "META-INF/container.xml", 1L * 1024 * 1024)
        val container = XmlParser.parse(containerBytes.decodeToString())
        val opfPath = descendants(container)
            .firstOrNull { local(it.name) == "rootfile" }
            ?.attributes?.get("full-path")
            ?: throw CorruptException("EPUB 缺少 container.xml 的 rootfile 声明")

        val opfBytes = inspector.readEntry(file, opfPath, 4L * 1024 * 1024)
        val opf = XmlParser.parse(opfBytes.decodeToString())

        val metadata = descendants(opf).firstOrNull { local(it.name) == "metadata" }
        val title = metadata?.children?.firstOrNull { local(it.name) == "title" }?.let { textOf(it) }
        val author = metadata?.children?.firstOrNull { local(it.name) == "creator" }?.let { textOf(it) }

        // manifest：id → href
        val manifest = HashMap<String, String>()
        for (item in descendants(opf)) {
            if (local(item.name) != "item") continue
            val id = item.attributes["id"] ?: continue
            val href = item.attributes["href"] ?: continue
            manifest[id] = href
        }

        // spine：idref 顺序即阅读顺序
        val spine = ArrayList<String>()
        for (ref in descendants(opf)) {
            if (local(ref.name) != "itemref") continue
            val idref = ref.attributes["idref"] ?: continue
            spine.add(idref)
        }
        if (spine.isEmpty() || manifest.isEmpty()) throw CorruptException("EPUB 缺少 manifest / spine")

        // toc.ncx（EPUB2）或 nav（EPUB3）：取章节名
        val labels = readLabels(file, inspector, opfPath, opf, manifest)

        val chapters = spine.mapNotNull { idref ->
            val href = manifest[idref] ?: return@mapNotNull null
            Chapter(href = href, label = labels[href])
        }
        if (chapters.isEmpty()) throw CorruptException("EPUB spine 没有可解析章节")
        return Book(title, author, chapters)
    }

    /** manifest 里的 href 相对 OPF 所在目录；读取 zip 条目时补全前缀。 */
    private fun resolveHref(opfPath: String, href: String): String {
        val base = opfPath.substringBeforeLast('/', "")
        return if (base.isEmpty()) href else "$base/$href"
    }

    private fun readLabels(
        file: File,
        inspector: ArchiveInspector,
        opfPath: String,
        opf: TreeNode,
        manifest: Map<String, String>,
    ): Map<String, String> {
        val out = HashMap<String, String>()
        // EPUB3：<item properties="nav">
        val navHref = descendants(opf)
            .firstOrNull { local(it.name) == "item" && it.attributes["properties"]?.contains("nav") == true }
            ?.attributes?.get("href")
        // EPUB2：<item media-type="application/x-dtbncx+xml">
        val ncxHref = descendants(opf)
            .firstOrNull {
                local(it.name) == "item" &&
                    it.attributes["media-type"] == "application/x-dtbncx+xml"
            }
            ?.attributes?.get("href")
        val href = navHref ?: ncxHref ?: return out
        val bytes = runCatching { inspector.readEntry(file, resolveHref(opfPath, href), 2L * 1024 * 1024) }.getOrNull()
            ?: return out
        val root = runCatching { XmlParser.parse(bytes.decodeToString()) }.getOrNull() ?: return out
        for (point in descendants(root)) {
            val name = local(point.name)
            if (name != "navPoint" && name != "navAnchor" && name != "a") continue
            val srcAttr = point.children
                .firstOrNull { local(it.name) == "content" }
                ?.attributes?.get("src")
                ?: point.attributes?.get("href")
                ?: continue
            val label = textOf(point).trim()
            val cleanSrc = srcAttr.substringBefore('#')
            if (label.isNotEmpty() && cleanSrc.isNotEmpty()) out.putIfAbsent(cleanSrc, label)
        }
        return out
    }

    private fun local(name: String?): String = (name ?: "").substringAfter(':')

    private fun textOf(node: TreeNode): String {
        val sb = StringBuilder()
        fun walk(n: TreeNode) {
            if (n.value != null) sb.append(n.value)
            n.children.forEach(::walk)
        }
        walk(node)
        return sb.toString().trim()
    }

    private fun descendants(root: TreeNode): Sequence<TreeNode> = sequence {
        val stack = ArrayDeque<TreeNode>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            yield(node)
            for (i in node.children.indices.reversed()) stack.addLast(node.children[i])
        }
    }
}
