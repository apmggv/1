package com.yg.goofradar.core

import com.yg.goofradar.model.Listing

/** 扫描结果的事件总线（Service → UI） */
object RadarBus {

    data class Event(
        val fresh: List<Listing>,
        val all: List<Listing>,
        val errors: List<String> = emptyList(),
        val note: String = "",
        val ts: Long = System.currentTimeMillis()
    )

    private val _events = kotlinx.coroutines.flow.MutableSharedFlow<Event>(
        replay = 1,
        extraBufferCapacity = 32
    )

    val events: kotlinx.coroutines.flow.SharedFlow<Event> = _events

    fun post(e: Event) {
        _events.tryEmit(e)
    }
}
