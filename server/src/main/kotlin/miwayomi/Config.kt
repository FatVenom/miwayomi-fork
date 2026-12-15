package miwayomi

import java.io.File
import java.net.ServerSocket

data class ServerConfig(
    val host: String = "0.0.0.0",
    val port: Int = 0,
    val dataDir: File = File("data"),
    val flareSolverrUrl: String? = "http://127.0.0.1:8191",
    val openBrowser: Boolean = true,
    val autoUpdate: Boolean = System.getenv("MIWAYOMI_NO_UPDATE")?.lowercase() !in setOf("1", "true", "yes"),
    val authEnabled: Boolean = System.getenv("MIWAYOMI_NO_AUTH")?.lowercase() !in setOf("1", "true", "yes"),
    val authUser: String? = System.getenv("MIWAYOMI_USER")?.takeIf { it.isNotBlank() },
    val authPass: String? = System.getenv("MIWAYOMI_PASS")?.takeIf { it.isNotBlank() },
) {
    val extensionsDir: File get() = File(dataDir, "extensions")
}

fun freePort(): Int = ServerSocket(0).use { it.localPort }

fun parseArgs(args: Array<String>): ServerConfig {
    var config = ServerConfig()
    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "--port", "-p" -> config = config.copy(port = args.getOrNull(i + 1)?.toIntOrNull() ?: config.port).also { i++ }
            "--host", "-h" -> config = config.copy(host = args.getOrNull(i + 1) ?: config.host).also { i++ }
            "--data", "-d" -> config = config.copy(dataDir = File(args.getOrNull(i + 1) ?: config.dataDir.path)).also { i++ }
            "--flaresolverr", "-f" -> {
                val url = args.getOrNull(i + 1)?.takeIf { it.isNotBlank() }
                config = config.copy(flareSolverrUrl = url).also { i++ }
            }
            "--no-open" -> config = config.copy(openBrowser = false)
            "--no-update" -> config = config.copy(autoUpdate = false)
            "--no-auth" -> config = config.copy(authEnabled = false)
            "--auth-user" -> config = config.copy(authUser = args.getOrNull(i + 1)?.takeIf { it.isNotBlank() }).also { i++ }
            "--auth-pass" -> config = config.copy(authPass = args.getOrNull(i + 1)?.takeIf { it.isNotBlank() }).also { i++ }
        }
        i++
    }
    if (config.port <= 0) config = config.copy(port = freePort())
    return config
}
