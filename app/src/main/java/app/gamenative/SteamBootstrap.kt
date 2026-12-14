package app.gamenative

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import timber.log.Timber

object SteamBootstrap {

    sealed class ProcessStatus {
        data object Init : ProcessStatus()
        data class Failed(val reason: String) : ProcessStatus()
        data object Ready : ProcessStatus()
        data object Closed : ProcessStatus()

        companion object {
            fun fromString(value: String): ProcessStatus {
                return when {
                    value == "INIT" -> Init
                    value.startsWith("FAILED:") -> Failed(value.substringAfter("FAILED:"))
                    value == "READY" -> Ready
                    value == "CLOSED" -> Closed
                    else -> Init
                }
            }
        }

        override fun toString(): String = when (this) {
            is Init -> "INIT"
            is Failed -> "FAILED:$reason"
            is Ready -> "READY"
            is Closed -> "CLOSED"
        }
    }

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var sqliteCompatLink: String? = null

    @Volatile
    private var hostProcess: Process? = null

    @Volatile
    private var hostCfg: HostCfg? = null

    private data class HostCfg(
        val context: Context,
        val libPath: String,
        val home: String,
        val master: String,
        val clientService: String,
        val extraEnv: Map<String, String>,
        val account: String?,
        val refreshToken: String?,
        val steamId64: Long,
    )

    fun start(
        context: Context,
        libsteamclientPath: String,
        wineSteamRootLinux: String,
        steam3Master: String,
        steamClientService: String,
        extraEnv: Map<String, String> = emptyMap(),
        accountName: String? = null,
        refreshToken: String? = null,
        steamId64: Long = 0L,
    ): Int {
        if (initialized) return 0
        installSqliteCompatLinkIfNeeded(libsteamclientPath)
        hostCfg = HostCfg(
            context = context.applicationContext,
            libPath = libsteamclientPath,
            home = wineSteamRootLinux,
            master = steam3Master,
            clientService = steamClientService,
            extraEnv = extraEnv,
            account = accountName?.takeIf { it.isNotEmpty() },
            refreshToken = refreshToken?.takeIf { it.isNotEmpty() },
            steamId64 = steamId64,
        )
        initialized = true
        return 0
    }

    fun stop() {
        if (!initialized) return
        stopHost()
        initialized = false
        hostCfg = null
        removeSqliteCompatLink()
    }

    private fun stopHost() {
        val p = hostProcess ?: return
        val pid = pidOf(p)
        if (pid != null) {
            runCatching { android.os.Process.sendSignal(pid, OsConstants.SIGTERM) }
            waitExit(p, 6000)
        }
        if (p.isAlive) {
            runCatching { p.destroy() }
            waitExit(p, 2000)
        }
        if (!p.isAlive) hostProcess = null
    }

    private fun waitExit(p: Process, timeoutMs: Int) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (p.isAlive && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(50) } catch (_: InterruptedException) { return }
        }
    }

    private fun pidOf(p: Process): Int? =
        runCatching { p.javaClass.getDeclaredField("pid").apply { isAccessible = true }.getInt(p) }.getOrNull()

    /** How many times [prepareApp] starts the host before it gives up. */
    internal const val HOST_ATTEMPTS = 4

    /**
     * Runs [attempt] until it reports [ProcessStatus.Ready], at most [attempts] times, and returns
     * the last status. The host picks its connection to Steam at random and one of its choices can
     * fail, so a failed logon is worth another start. [beforeRetry] gets the number of the attempt
     * that just failed.
     */
    internal fun startWithRetries(
        attempts: Int,
        beforeRetry: (Int) -> Unit = {},
        attempt: () -> ProcessStatus,
    ): ProcessStatus {
        var status: ProcessStatus = ProcessStatus.Closed
        for (n in 1..attempts) {
            status = attempt()
            if (status is ProcessStatus.Ready) return status
            if (n < attempts) beforeRetry(n)
        }
        return status
    }

    /**
     * [configVdf] without the Steam client's record of its last connection attempt: the
     * `RecentWebSocket*Failures` values and the `CMWebSocket` ping block. With that record in
     * place a host started seconds later skips its random choice between UDP and WebSockets and
     * repeats the connection that just failed.
     */
    internal fun withoutConnectionChoice(configVdf: String): String {
        val kept = ArrayList<String>()
        var skipDepth = -1 // -1: copying; 0: block name seen, waiting for "{"; >0: inside the block
        for (line in configVdf.split('\n')) {
            val t = line.trim()
            when {
                skipDepth == 0 && t == "{" -> skipDepth = 1
                skipDepth > 0 -> if (t == "{") skipDepth++ else if (t == "}" && --skipDepth == 0) skipDepth = -1
                t == "\"CMWebSocket\"" -> skipDepth = 0
                t.startsWith("\"RecentWebSocket443Failures\"") || t.startsWith("\"RecentWebSocketNon443Failures\"") -> {}
                else -> { skipDepth = -1; kept.add(line) }
            }
        }
        return kept.joinToString("\n")
    }

    private fun forgetConnectionChoice(configVdf: File) {
        runCatching {
            if (!configVdf.isFile) return
            val text = configVdf.readText()
            val cleaned = withoutConnectionChoice(text)
            if (cleaned != text) configVdf.writeText(cleaned)
        }.onFailure { Timber.w(it, "Could not reset the Steam connection record in %s", configVdf) }
    }

    /** Starts the host for [appId] and waits for it to log on. True when the host is ready. */
    fun prepareApp(appId: Int): Boolean {
        val cfg = hostCfg
        if (!initialized || cfg == null || appId <= 0) return false

        val hostBin = File(cfg.context.applicationInfo.nativeLibraryDir, "libsteambootstrap.so")
        if (!hostBin.exists()) return false

        val status = startWithRetries(
            attempts = HOST_ATTEMPTS,
            beforeRetry = { n ->
                Timber.w("Steam host attempt %d of %d did not log on; starting it again", n, HOST_ATTEMPTS)
                // The host writes its config as it exits, so it has to be gone before the record is cleared.
                stopHost()
                forgetConnectionChoice(File(cfg.home, "Steam/config/config.vdf"))
                try { Thread.sleep(1000) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            },
        ) { startHostOnce(cfg, hostBin, appId) }
        if (status !is ProcessStatus.Ready) Timber.w("Steam host is not ready after %d attempts: %s", HOST_ATTEMPTS, status)
        return status is ProcessStatus.Ready
    }

    /** One start of the host. Returns its status once it is ready, has failed, has exited or 60 s have passed. */
    private fun startHostOnce(cfg: HostCfg, hostBin: File, appId: Int): ProcessStatus {
        stopHost()

        val readyFile = File(cfg.context.cacheDir, "sb_host_ready").apply {
            delete()
            writeText("INIT")
        }

        val logFile = File(cfg.context.cacheDir, "sb_host.log")

        val pb = ProcessBuilder(
            hostBin.absolutePath,
            appId.toString(),
            cfg.libPath,
            readyFile.absolutePath,
        )
        pb.redirectErrorStream(true)
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
        pb.environment().apply {
            put("HOME", cfg.home)
            put("Steam3Master", cfg.master)
            put("SteamClientService", cfg.clientService)
            for ((k, v) in cfg.extraEnv) put(k, v)
            cfg.account?.let { put("SB_ACCOUNT", it) }
            cfg.refreshToken?.let { put("SB_REFRESH_TOKEN", it) }
            if (cfg.steamId64 != 0L) put("SB_STEAMID64", cfg.steamId64.toString())
        }

        val proc = try { pb.start() } catch (_: Throwable) { return ProcessStatus.Closed }
        hostProcess = proc

        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            val status = getProcessStatus()
            if (status !is ProcessStatus.Init) return status
            if (!proc.isAlive) return ProcessStatus.Closed

            try { Thread.sleep(100) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return status
            }
        }
        return ProcessStatus.Init
    }

    fun getProcessStatus(): ProcessStatus {
        val cfg = hostCfg ?: return ProcessStatus.Init
        val readyFile = File(cfg.context.cacheDir, "sb_host_ready")

        if (!readyFile.exists()) {
            return if (hostProcess?.isAlive == true) {
                ProcessStatus.Init
            } else {
                ProcessStatus.Closed
            }
        }

        val content = runCatching { readyFile.readText().trim() }.getOrNull() ?: ""
        return if (content.isEmpty()) {
            ProcessStatus.Init
        } else {
            ProcessStatus.fromString(content)
        }
    }

    private fun installSqliteCompatLinkIfNeeded(libsteamclientPath: String) {
        if (!needsSqliteCompatLink()) return
        installSqliteCompatLink(libsteamclientPath)
    }

    private fun needsSqliteCompatLink(): Boolean {
        val is64Bit = android.os.Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        val systemSqlitePath = if (is64Bit) "/system/lib64/libsqlite.so" else "/system/lib/libsqlite.so"
        if (!File(systemSqlitePath).exists()) return false
        return checkSystemSqliteSymbols(systemSqlitePath) ?: true
    }

    private fun checkSystemSqliteSymbols(systemSqlitePath: String): Boolean? {
        val readelfPath = listOf("/system/bin/readelf", "/system/xbin/readelf")
            .firstOrNull { File(it).exists() } ?: return null
        return try {
            val process = ProcessBuilder(readelfPath, "-s", systemSqlitePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (process.waitFor() != 0) return null
            output.contains("OpenSSL_add_all_algorithms")
        } catch (_: Exception) {
            null
        }
    }

    private fun installSqliteCompatLink(libsteamclientPath: String) {
        val libDir = File(libsteamclientPath).parentFile ?: return
        val link = File(libDir, "libsqlite.so")
        try {
            val existingTarget = runCatching { Os.readlink(link.absolutePath) }.getOrNull()
            if (existingTarget == null && link.exists()) return
            if (existingTarget != "libsqlite3.so.0") {
                if (existingTarget != null) link.delete()
                Os.symlink("libsqlite3.so.0", link.absolutePath)
            }
            sqliteCompatLink = link.absolutePath
        } catch (_: ErrnoException) {
        }
    }

    private fun removeSqliteCompatLink() {
        val path = sqliteCompatLink ?: return
        sqliteCompatLink = null
        if (runCatching { Os.readlink(path) }.getOrNull() != "libsqlite3.so.0") return
        File(path).delete()
    }
}
