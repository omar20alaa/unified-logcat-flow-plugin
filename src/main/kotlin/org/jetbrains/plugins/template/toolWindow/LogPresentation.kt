
package org.jetbrains.plugins.template.toolWindow

object LogPresentation {

    private val noiseTags = setOf(
        "gralloc",
        "mali_winsys",
        "BufferQueue",
        "GraphicBufferAllocator",
        "OpenGLRenderer",
        "SurfaceFlinger",
        "TextClassifierImpl",
        "AudioManagerEx",
        "zygote"
    )

    private val noisePatterns = listOf(
        "Application backgrounded at:",
        "EGLNativeWindowType",
        "disconnect failed",
        "extraneous bytes at the end of the central directory"
    )

    fun isNoise(tag: String, message: String = ""): Boolean {
        val normalizedTag = tag.trim()

        if (noiseTags.any { it.equals(normalizedTag, ignoreCase = true) }) {
            return true
        }

        if (
            normalizedTag == "System.out" &&
            message.contains("printLog => NativeCrypto_SSL_CTX_new")
        ) {
            return true
        }

        return noisePatterns.any {
            message.contains(it, ignoreCase = true)
        }
    }

    fun prettyPrintJson(message: String): String {
        val start = message.indexOfFirst {
            it == '{' || it == '['
        }

        if (start == -1) return message

        val candidate = message.substring(start).trim()

        return try {
            val json = com.google.gson.JsonParser().parse(candidate)

            val prettyJson = com.google.gson.GsonBuilder()
                .setPrettyPrinting()
                .create()
                .toJson(json)

            message.substring(0, start) + prettyJson
        } catch (_: Exception) {
            message
        }
    }

    fun prepareMessage(message: String): String {
        return prettyPrintJson(message)
    }
}
