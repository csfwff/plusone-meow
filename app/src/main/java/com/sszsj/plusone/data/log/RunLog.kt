package com.sszsj.plusone.data.log

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 运行日志。
 *
 * 目的不是"日志框架"，是**排错取证**：以前每次出问题都得远程盯手机，加了这个之后
 * 用户只要导出一次文本，就能看到每一步做了什么、依据是什么、最后为什么没继续。
 *
 * 环形保存最近约 60KB，超过就截尾，不会无限膨胀。
 */
class RunLog(context: Context) {

    private val prefs = context.getSharedPreferences("plusone_runlog", Context.MODE_PRIVATE)

    fun line(area: String, text: String) {
        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = "[$ts] $area | $text\n"
        val current = prefs.getString(KEY, "").orEmpty()
        val merged = current + entry
        val trimmed = if (merged.length > MAX_BYTES) merged.takeLast(MAX_BYTES) else merged
        prefs.edit().putString(KEY, trimmed).apply()
    }

    fun snapshot(): List<String> =
        prefs.getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }

    /** 导出到应用外部目录下的 logs/，返回文件路径。 */
    fun export(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, "logs").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(dir, "plusone-$stamp.txt")
        file.writeText(snapshot().joinToString("\n"))
        return file
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        private const val KEY = "lines"
        private const val MAX_BYTES = 60_000
    }
}
