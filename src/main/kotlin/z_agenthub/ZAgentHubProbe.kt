package z_agenthub

import lingofuse.JsonValue
import java.util.LinkedHashMap

/** Interoperability probe for LingoFuse-kotlinAgent. */
object ZAgentHubProbe {

    private class ProbeOptions {
        var endpoint: String = envOr("Z_AGENTHUB_ENDPOINT", ZAgentHubClient.DEFAULT_ENDPOINT)
        var appName: String = envOr("Z_AGENTHUB_APP", ZAgentHubClient.DEFAULT_APP_NAME)
        var token: String = envOr("Z_AGENTHUB_TOKEN", "")
        var timeoutMs: Long = 10_000L
        var sessionId: String = envOr("Z_AGENTHUB_SESSION", "")
        var title: String = "kotlin-agent probe"
        var keepSession: Boolean = false
        var deleteSession: Boolean = false
        var chat: String = ""
        var help: Boolean = false
    }

    private fun envOr(name: String, fallback: String): String {
        val value = System.getenv(name)
        return if (value.isNullOrBlank()) fallback else value.trim()
    }

    private fun parseArgs(args: Array<String>): ProbeOptions {
        val opts = ProbeOptions()
        var i = 0
        while (i < args.size) {
            val arg = args[i]
            when (arg) {
                "--endpoint" -> { opts.endpoint = value(args, ++i, arg) }
                "--app" -> { opts.appName = value(args, ++i, arg) }
                "--token" -> { opts.token = value(args, ++i, arg) }
                "--timeout" -> {
                    val raw = value(args, ++i, arg)
                    opts.timeoutMs = raw.toLongOrNull()
                        ?: throw IllegalArgumentException("invalid --timeout value: $raw")
                }
                "--session" -> { opts.sessionId = value(args, ++i, arg) }
                "--title" -> { opts.title = value(args, ++i, arg) }
                "--chat" -> { opts.chat = value(args, ++i, arg) }
                "--keep-session" -> { opts.keepSession = true }
                "--delete-session" -> { opts.deleteSession = true }
                "--help", "-h" -> { opts.help = true }
                else -> throw IllegalArgumentException("unexpected argument: $arg")
            }
            i++
        }
        return opts
    }

    private fun value(args: Array<String>, index: Int, flag: String): String {
        if (index >= args.size) throw IllegalArgumentException("missing value for $flag")
        return args[index]
    }

    private fun usage() {
        System.err.println("Usage: ZAgentHubProbe [--endpoint ADDR] [--app APP] [--token TOKEN]")
        System.err.println("  [--timeout MS] [--session ID] [--title TEXT] [--keep-session] [--chat MESSAGE]")
        System.err.println("  [--delete-session]")
    }

    private fun boolField(node: JsonValue?, field: String): Boolean {
        val value = (node as? JsonValue.Obj)?.get(field) as? JsonValue.Bool
        return value?.value == true
    }

    private fun arraySize(node: JsonValue?, field: String): Int {
        return ((node as? JsonValue.Obj)?.get(field) as? JsonValue.Arr)?.size ?: 0
    }

    private fun text(node: JsonValue?): String = (node as? JsonValue.Str)?.value ?: ""

    private fun run(opts: ProbeOptions): Map<String, Any?> {
        val timeoutMs = if (opts.timeoutMs <= 0L) 10_000L else opts.timeoutMs
        val clientOptions = ZAgentHubClient.Options(
            endpoint = opts.endpoint,
            appName = opts.appName,
            timeoutMs = timeoutMs,
            token = opts.token
        )
        val client = ZAgentHubClient(clientOptions)
        try {
            client.connect()
            val info = client.serviceInfo()
            val health = client.health()
            val manifest = client.manifest()
            val tools = client.tools()

            var createdHere = false
            var sessionId = opts.sessionId.trim()
            if (sessionId.isEmpty()) {
                val created = client.createSession(opts.title, "default")
                sessionId = created.id
                createdHere = true
            }
            val session = client.getSession(sessionId)
            val listed = client.listSessions(100)
            val listContains = listed.sessions.any { it.id == sessionId }

            val result = LinkedHashMap<String, Any?>()
            result["language"] = "kotlin"
            result["client"] = "LingoFuse-kotlinAgent"
            result["endpoint"] = opts.endpoint
            result["app"] = opts.appName
            result["service"] = text(info["name"])
            result["version"] = text(info["version"])
            result["app_name"] = text(info["app_name"])
            result["apis_count"] = arraySize(info, "apis")
            result["health_ok"] = boolField(health, "ok")
            result["manifest_kind"] = text(manifest["kind"])
            result["tools_count"] = arraySize(tools, "tools")
            result["session_id"] = session.id
            result["session_title"] = session.title
            result["session_ok"] = session.id == sessionId
            result["list_count"] = listed.count
            result["list_contains_session"] = listContains
            result["roundtrip"] = true

            if (opts.chat.trim().isNotEmpty()) {
                try {
                    val chatResult = client.chat(opts.chat, ZAgentHubClient.ChatOptions(sessionId = sessionId))
                    result["chat_ok"] = true
                    result["chat_task_id"] = chatResult.taskId
                    result["chat_answer"] = chatResult.answer
                } catch (e: ZAgentHubClient.ApiException) {
                    result["chat_ok"] = false
                    result["chat_error"] = e.message ?: ""
                }
            }

            if ((createdHere && !opts.keepSession) || opts.deleteSession) {
                client.deleteSession(sessionId)
                result["session_deleted"] = true
            }
            return result
        } finally {
            client.close()
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val opts = try {
            parseArgs(args)
        } catch (e: IllegalArgumentException) {
            System.err.println("[kotlin-agent probe] ${e.message}")
            usage()
            System.exit(2)
            return
        }
        if (opts.help) {
            usage()
            return
        }
        try {
            val result = run(opts)
            println(JsonValue.of(result).toJson())
        } catch (e: Exception) {
            System.err.println("[kotlin-agent probe] ERROR: ${e.message}")
            System.exit(1)
        }
    }
}