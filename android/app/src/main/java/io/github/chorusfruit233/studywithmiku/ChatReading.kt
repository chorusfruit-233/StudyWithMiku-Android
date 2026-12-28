package io.github.chorusfruit233.studywithmiku

internal const val CHAT_LIMIT = 500

/** The server may return the same timestamp for multiple messages. Use the timeline's ID tie-break. */
internal data class ChatReading(val timestamp: Long = 0, val id: String = "") {
    fun advance(message: ChatMessage): ChatReading {
        val time = message.timestamp
        return if (time > timestamp || (time == timestamp && time > 0 && message.id > id))
            ChatReading(time,message.id) else this
    }

    fun indexIn(messages: List<ChatMessage>): Int {
        val exact = messages.indexOfLast { it.id == id }
        if (exact >= 0) return exact
        return messages.indexOfLast { it.timestamp < timestamp || (it.timestamp == timestamp && it.id <= id) }
    }
}
