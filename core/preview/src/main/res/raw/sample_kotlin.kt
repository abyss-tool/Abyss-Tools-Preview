package com.abyss.tools.core.preview

/** 离线预览内核的入口契约。 */
interface PreviewRenderer {
    val key: String
    fun supports(signal: String): Boolean
}

fun main() {
    val formats = listOf("pdf", "xlsx", "md")
    formats.forEach { format ->
        println("renderer: $format")
    }
}
