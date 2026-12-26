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

    private val gson = com.google.gson.GsonBuilder()
        .setPrettyPrinting()
        .serializeNulls()
        .disableHtmlEscaping()
        .create()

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

    fun formatJson(text: String): String? {
        val t = text.trim()
        val looksLikeJson = (t.startsWith("{") && t.endsWith("}")) ||
                (t.startsWith("[") && t.endsWith("]"))
        if (!looksLikeJson) return null

        return try {
            gson.toJson(com.google.gson.JsonParser.parseString(t))
        } catch (_: Exception) {
            null
        }
    }

    fun prettyPrintJson(message: String): String {
        val start = message.indexOfFirst { it == '{' || it == '[' }
        if (start == -1) return message

        val json = formatJson(message.substring(start)) ?: return message
        return message.substring(0, start) + json
    }

    fun prepareMessage(message: String): String {
        return prettyPrintJson(message)
    }
}