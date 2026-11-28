package com.yg.goofradar.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 运行日志（只在内存里，方便 UI 显示最近一次失败原因） */
object RadarLog {

    private const val CAP = 200
    private val lock = Any()
    private val lines = ArrayDeque<String>()
    private var last = ""

    fun add(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
        synchronized(lock) {
            lines.addLast("$ts $msg")
            while (lines.size > CAP) lines.removeFirst()
            last = msg
        }
    }

    fun last(): String = synchronized(lock) { last }

    fun dump(): List<String> = synchronized(lock) { lines.toList() }

    fun clear() = synchronized(lock) {
        lines.clear()
        last = ""
    }
}
