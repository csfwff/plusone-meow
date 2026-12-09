package com.sszsj.plusone.automation.web

import android.content.Context
import java.io.File

/**
 * 抓取文件的落地位置。
 *
 * 优先用**外部私有目录**（`/sdcard/Android/data/<pkg>/files/captures`）：
 * 这样 `adb pull` 能直接取走，不用 `run-as` + 重定向（那条路在 PowerShell 里还会把 UTF-8 写坏）。
 * 外部存储不可用时退回到内部私有目录。
 */
object CaptureStore {

    fun dir(context: Context): File {
        val base = context.getExternalFilesDir("captures") ?: File(context.filesDir, "captures")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun list(context: Context): List<File> =
        dir(context).listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
}
