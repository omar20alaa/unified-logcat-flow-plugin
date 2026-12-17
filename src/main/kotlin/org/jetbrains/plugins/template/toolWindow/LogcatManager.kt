package org.jetbrains.plugins.template.toolWindow

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class LogcatManager {

    @Volatile
    private var logcatProcess: Process? = null

    @Volatile
    private var isRunning = false

    @Volatile
    private var sessionId = 0

    @Volatile
    private var readerThread: Thread? = null

    @Volatile
    private var pidRefreshThread: Thread? = null

    private val logPattern = Regex(
        """^(?:\d{2}-\d{2}|\d{4}-\d{2}-\d{2})\s+\d{2}:\d{2}:\d{2}\.\d+\s+(\d+)\s+(\d+)\s+([VDIWEAFS])\s+([^:]+):\s?(.*)$"""
    )

    @Synchronized
    fun start(
        adbPath: String,
        deviceSerial: String,
        packages: List<String>,
        onLog: (String, String) -> Unit,
        onStatus: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()

        if (packages.isEmpty()) {
            onStatus("Select at least one application")
            return
        }

        val currentSession = sessionId
        isRunning = true

        val selectedPackages = packages.distinct()

        Thread {
            val pidToPackage = ConcurrentHashMap<String, String>()

            try {
                onStatus("Finding application processes...")

                refreshPidMapping(
                    adbPath, deviceSerial, selectedPackages, pidToPackage
                )

                val process = ProcessBuilder(
                    adbPath, "-s", deviceSerial, "logcat", "-v", "threadtime"
                ).redirectErrorStream(true).start()

                if (!isRunning || sessionId != currentSession) {
                    process.destroyForcibly()
                    return@Thread
                }

                logcatProcess = process

                if (pidToPackage.isEmpty()) {
                    onStatus("Waiting for selected applications...")
                } else {
                    onStatus(
                        "Monitoring ${pidToPackage.values.distinct().size} applications..."
                    )
                }

                val pidThread = Thread {
                    var previousPackages = pidToPackage.values.toSet()

                    while (isRunning && sessionId == currentSession) {
                        try {
                            Thread.sleep(2000)

                            if (!isRunning || sessionId != currentSession) {
                                break
                            }

                            refreshPidMapping(
                                adbPath, deviceSerial, selectedPackages, pidToPackage
                            )

                            val currentPackages = pidToPackage.values.toSet()

                            if (currentPackages != previousPackages) {
                                previousPackages = currentPackages

                                if (currentPackages.isEmpty()) {
                                    onStatus("Waiting for selected applications...")
                                } else {
                                    onStatus(
                                        "Monitoring ${currentPackages.size} applications..."
                                    )
                                }
                            }
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }.apply {
                    name = "UnifiedLogcatPidMonitor"
                    isDaemon = true
                    start()
                }

                pidRefreshThread = pidThread

                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (!isRunning || sessionId != currentSession) {
                            return@forEach
                        }

                        val match = logPattern.matchEntire(line) ?: return@forEach

                        val pid = match.groupValues[1]

                        val packageName = pidToPackage[pid] ?: return@forEach

                        onLog(packageName, line)
                    }
                }

                if (isRunning && sessionId == currentSession) {
                    onStatus("Logcat process stopped")
                }

            } catch (exception: Exception) {
                if (isRunning && sessionId == currentSession) {
                    onError(
                        exception.message ?: "Unable to read Logcat"
                    )
                }
            } finally {
                if (sessionId == currentSession) {
                    isRunning = false
                    logcatProcess?.destroy()
                    logcatProcess = null
                    pidRefreshThread?.interrupt()
                    pidRefreshThread = null
                    readerThread = null
                }
            }
        }.apply {
            name = "UnifiedLogcatReader"
            isDaemon = true
            readerThread = this
            start()
        }
    }

    private fun refreshPidMapping(
        adbPath: String,
        deviceSerial: String,
        packages: List<String>,
        pidToPackage: ConcurrentHashMap<String, String>
    ) {
        packages.forEach { packageName ->

            if (!isRunning) return

            val process = try {
                ProcessBuilder(
                    adbPath, "-s", deviceSerial, "shell", "pidof", packageName
                ).redirectErrorStream(true).start()
            } catch (_: Exception) {
                return@forEach
            }

            val completed = try {
                process.waitFor(5, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                process.destroyForcibly()
                return
            }

            if (!completed) {
                process.destroyForcibly()
                return@forEach
            }

            val output = try {
                process.inputStream.bufferedReader().use { it.readText() }.trim()
            } catch (_: Exception) {
                return@forEach
            }

            val newPids = output.split(Regex("\\s+")).filter { it.isNotBlank() }

            pidToPackage.entries.removeIf {
                it.value == packageName
            }

            newPids.forEach { pid ->
                pidToPackage[pid] = packageName
            }
        }
    }

    @Synchronized
    fun stop() {
        sessionId++
        isRunning = false

        pidRefreshThread?.interrupt()
        pidRefreshThread = null

        readerThread?.interrupt()
        readerThread = null

        logcatProcess?.destroyForcibly()
        logcatProcess = null
    }
}
