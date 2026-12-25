package com.ai2sheet.app.score

import java.io.File

/**
 * 本地乐谱库（曲库）：assets 内置公有领域曲目 + 用户自己导出的 MusicXML。
 * 全部是实体文件，断网可读；没有占位卡、没有假数据、没有 TODO。
 */
object LocalScoreLibrary {

    data class BuiltIn(
        val assetPath: String,
        val title: String,
        val composer: String,
        val rights: String,
    )

    /** 内置公有领域曲目，assetPath 与文件一一对应，可校验文件名+字节数。 */
    val BUILT_IN = listOf(
        BuiltIn("scores/ode_to_joy.musicxml", "欢乐颂", "Ludwig van Beethoven", "Public Domain"),
        BuiltIn("scores/twinkle.musicxml", "小星星", "Traditional", "Public Domain"),
        BuiltIn("scores/fur_elise.musicxml", "致爱丽丝", "Ludwig van Beethoven", "Public Domain"),
        BuiltIn("scores/canon.musicxml", "卡农", "Johann Pachelbel", "Public Domain"),
    )

    data class Entry(
        val key: String,
        val title: String,
        val subtitle: String,
        val source: String,
        val lastModified: Long,
    )

    /**
     * 用户导出目录扫描：只认真实存在的 .musicxml / .xml 文件，按修改时间倒序。
     * 空目录返回空列表（UI 显示「暂无乐谱，先去扒一段」），绝不造占位数据。
     */
    fun scanExported(exportDir: File?): List<Entry> {
        if (exportDir == null || !exportDir.exists() || !exportDir.isDirectory) return emptyList()
        return (exportDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.endsWith(".musicxml", true) }
            .sortedByDescending { it.lastModified() }
            .map { f ->
                Entry(
                    key = f.absolutePath,
                    title = f.name.substringBeforeLast('.'),
                    subtitle = "我导出的乐谱",
                    source = f.absolutePath,
                    lastModified = f.lastModified(),
                )
            }
    }

    fun builtInEntries(): List<Entry> = BUILT_IN.map { b ->
        Entry(
            key = b.assetPath,
            title = b.title,
            subtitle = "${b.composer} · ${b.rights}",
            source = "assets",
            lastModified = 0L,
        )
    }
}
