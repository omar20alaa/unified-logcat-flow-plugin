
package org.jetbrains.plugins.template.toolWindow

import java.io.File
import java.util.concurrent.TimeUnit

data class AdbDevice(
    val serial: String,
    val state: String,
    val details: String
) {
    override fun toString(): String {
        return "$serial ($state)"
    }
}

object AdbManager {

    fun getInstalledPackages(
        adbPath: String,
        deviceSerial: String
    ): List<String> {
        val process = ProcessBuilder(
            adbPath,
            "-s",
            deviceSerial,
            "shell",
            "pm",
            "list",
            "packages",
            "-3"
        )
            .redirectErrorStream(true)
            .start()

        val outputFuture = java.util.concurrent.CompletableFuture.supplyAsync {
            process.inputStream.bufferedReader().use { it.readLines() }
        }

        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw IllegalStateException("Package listing timed out after 30 seconds")
        }

        val output = outputFuture.get(5, TimeUnit.SECONDS)

        if (process.exitValue() != 0) {
            throw IllegalStateException(
                "Unable to list installed packages: ${output.joinToString("\n")}"
            )
        }

        return output
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }
            .filter { it.isNotBlank() }
            .sorted()
    }

    fun findAdb(): String? {
        val sdkPaths = listOfNotNull(
            System.getenv("ANDROID_SDK_ROOT"),
            System.getenv("ANDROID_HOME"),
            System.getenv("LOCALAPPDATA")?.let {
                "$it\\Android\\Sdk"
            }
        )

        val executable = if (
            System.getProperty("os.name").lowercase().contains("windows")
        ) {
            "adb.exe"
        } else {
            "adb"
        }

        for (sdkPath in sdkPaths) {
            val adb = File(
                sdkPath,
                "platform-tools/$executable"
            )

            if (adb.exists()) {
                return adb.absolutePath
            }
        }

        return "adb"
    }

    fun getDevices(adbPath: String): List<AdbDevice> {
        val process = ProcessBuilder(adbPath, "devices", "-l")
            .redirectErrorStream(true)
            .start()

        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw IllegalStateException("ADB command timed out")
        }

        val output = process.inputStream
            .bufferedReader()
            .use { it.readLines() }

        if (process.exitValue() != 0) {
            throw IllegalStateException("ADB command failed")
        }

        return output.drop(1)
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.trim().split(Regex("\\s+"))

                if (parts.size < 2) return@mapNotNull null

                AdbDevice(
                    serial = parts[0],
                    state = parts[1],
                    details = line
                )
            }
    }
}
