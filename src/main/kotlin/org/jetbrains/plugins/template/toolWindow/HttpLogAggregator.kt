
package org.jetbrains.plugins.template.toolWindow

data class LogEntry(
    val time: String,
    val app: String,
    val level: String,
    val tag: String,
    var message: String,
    val pid: String,
    val tid: String
)

data class AggregationResult(
    val entry: LogEntry,
    val isNew: Boolean
)

class HttpLogAggregator {

    private val pending = mutableMapOf<String, LogEntry>()

    fun consume(entry: LogEntry): AggregationResult {
        if (entry.tag.trim() != "okhttp.OkHttpClient") {
            return AggregationResult(entry, true)
        }

        val key = "${entry.pid}:${entry.tid}"
        val message = entry.message.trim()
        val current = pending[key]

        if (message.startsWith("--> END")) {
            if (current != null) {
                current.message += "\n$message"
                return AggregationResult(current, false)
            }

            return AggregationResult(entry, true)
        }

        if (message.startsWith("<-- END")) {
            if (current != null) {
                current.message += "\n$message"
                pending.remove(key)
                return AggregationResult(current, false)
            }

            return AggregationResult(entry, true)
        }

        if (message.startsWith("--> ")) {
            val transaction = LogEntry(
                time = entry.time,
                app = entry.app,
                level = "D",
                tag = "HTTP",
                message = "REQUEST\n$message",
                pid = entry.pid,
                tid = entry.tid
            )

            pending[key] = transaction
            return AggregationResult(transaction, true)
        }

        if (current != null) {
            if (message.startsWith("<-- ")) {
                current.message += "\n\nRESPONSE\n$message"
            } else {
                current.message += "\n$message"
            }

            return AggregationResult(current, false)
        }

        return AggregationResult(entry, true)
    }

    fun clear() {
        pending.clear()
    }
}
