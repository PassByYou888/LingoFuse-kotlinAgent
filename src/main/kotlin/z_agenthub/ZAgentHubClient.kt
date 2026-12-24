package z_agenthub

import lingofuse.DataHandle
import lingofuse.Framework
import lingofuse.JsonValue
import lingofuse.LfIo
import lingofuse.LingoFuseStatus
import lingofuse.NetworkEvents
import lingofuse.address.Target
import lingofuse.errors.LingoFuseException
import java.util.ArrayList
import java.util.LinkedHashMap

/**
 * Official Kotlin client for the unified Z-AgentHub LingoFuse JSON protocol.
 *
 * The client is a thin typed layer over the 22 JSON APIs exposed by the
 * `ZAgentHub` application. The production transport uses the vendored
 * LingoFuse Kotlin binding; tests can inject a mock [Transport].
 */
class ZAgentHubClient internal constructor(
    options: Options,
    private var transport: Transport?
) : AutoCloseable {

    val options: Options = options.normalized()

    constructor(options: Options = Options()) : this(options, null)

    /** Opens the process-wide LingoFuse connection if not already open. */
    @Synchronized
    @Throws(ApiException::class)
    fun connect() {
        if (transport != null) return
        transport = LingoFuseTransport.connect(options)
    }

    @Synchronized
    @Throws(ApiException::class)
    private fun ensureTransport(): Transport {
        val current = transport
        if (current != null) return current
        val opened = LingoFuseTransport.connect(options)
        transport = opened
        return opened
    }

    /** Releases the LingoFuse connection. */
    @Synchronized
    @Throws(ApiException::class)
    override fun close() {
        val current = transport
        transport = null
        current?.close()
    }

    /**
     * Invokes any of the 22 Z-AgentHub APIs and returns the decoded object.
     * Business APIs return an envelope; `service_info` returns the service
     * object directly.
     */
    @Throws(ApiException::class)
    fun callRaw(apiName: String, payload: JsonValue.Obj? = null): JsonValue.Obj {
        val name = apiName.trim()
        if (name.isEmpty()) {
            throw ApiException("", "INVALID_ARGUMENT", "api name must not be empty", null, null)
        }
        val requestFields = LinkedHashMap<String, JsonValue>()
        if (payload != null) requestFields.putAll(payload.fields)
        if (options.token.isNotEmpty() && !requestFields.containsKey("token")) {
            requestFields["token"] = JsonValue.Str(options.token)
        }
        val request = JsonValue.Obj(requestFields)
        val current = ensureTransport()
        val response = current.call(name, request, options.timeoutMs)
        if (response !is JsonValue.Obj) {
            throw ApiException(name, "INVALID_RESPONSE", "response is not a JSON object", null, response)
        }
        return response
    }

    @Throws(ApiException::class)
    private fun requestData(apiName: String, payload: JsonValue.Obj?): JsonValue.Obj {
        val raw = callRaw(apiName, payload)
        val okNode = raw["ok"]
        if (okNode !is JsonValue.Bool) {
            throw ApiException(apiName, "INVALID_RESPONSE", "response is missing the ok field", null, raw)
        }
        if (!okNode.value) {
            val status = (raw["status"] as? JsonValue.Num)?.asLongOrNull()?.toInt()
            var message = (raw["error"] as? JsonValue.Str)?.value ?: ""
            if (message.isEmpty()) message = "API $apiName failed"
            throw ApiException(apiName, "API_ERROR", message, status, raw)
        }
        val data = raw["data"]
        if (data == null || data is JsonValue.Null) return JsonValue.Obj(emptyMap())
        if (data !is JsonValue.Obj) {
            throw ApiException(apiName, "INVALID_RESPONSE", "data field is not a JSON object", null, raw)
        }
        return data
    }

    /** Calls `service_info`; returns the service object directly. */
    @Throws(ApiException::class)
    fun serviceInfo(): JsonValue.Obj {
        val raw = callRaw("service_info", null)
        val okNode = raw["ok"]
        if (okNode is JsonValue.Bool && !okNode.value) {
            val status = (raw["status"] as? JsonValue.Num)?.asLongOrNull()?.toInt()
            var message = (raw["error"] as? JsonValue.Str)?.value ?: ""
            if (message.isEmpty()) message = "service_info failed"
            throw ApiException("service_info", "API_ERROR", message, status, raw)
        }
        return raw
    }

    @Throws(ApiException::class)
    fun health(): JsonValue.Obj = requestData("health", null)

    @Throws(ApiException::class)
    fun manifest(): JsonValue.Obj = requestData("manifest", null)

    @Throws(ApiException::class)
    fun tools(): JsonValue.Obj = requestData("tools", null)

    /** Creates a session; an empty agent defaults to `default`. */
    @Throws(ApiException::class)
    fun createSession(title: String?, agent: String?): Session {
        val fields = LinkedHashMap<String, JsonValue>()
        fields["title"] = JsonValue.Str(title ?: "")
        fields["agent"] = JsonValue.Str(agent?.trim()?.takeIf { it.isNotEmpty() } ?: "default")
        val data = requestData("create_session", JsonValue.Obj(fields))
        val raw = data["session"]
        if (raw !is JsonValue.Obj) {
            throw ApiException("create_session", "INVALID_RESPONSE", "response contains no session", null, data)
        }
        val session = Session.fromJson(raw)
        if (session.id.isBlank()) {
            throw ApiException("create_session", "INVALID_RESPONSE", "session id is empty", null, data)
        }
        return session
    }

    /** Lists sessions; `limit <= 0` omits the limit field. */
    @Throws(ApiException::class)
    fun listSessions(limit: Int): SessionList {
        val fields = LinkedHashMap<String, JsonValue>()
        if (limit > 0) fields["limit"] = JsonValue.Num(limit.toString())
        val data = requestData("list_sessions", JsonValue.Obj(fields))
        val list = SessionList()
        val sessionsNode = data["sessions"]
        if (sessionsNode is JsonValue.Arr) {
            for (item in sessionsNode.items) {
                list.sessions.add(Session.fromJson(item))
            }
        }
        val reported = (data["count"] as? JsonValue.Num)?.asLongOrNull()?.toInt()
        list.count = if (reported != null && reported != 0) reported else list.sessions.size
        return list
    }

    /** Reads one session by id. */
    @Throws(ApiException::class)
    fun getSession(sessionId: String?): Session {
        val fields = LinkedHashMap<String, JsonValue>()
        fields["session_id"] = JsonValue.Str(sessionId ?: "")
        val data = requestData("get_session", JsonValue.Obj(fields))
        val raw = data["session"]
        if (raw !is JsonValue.Obj) {
            throw ApiException("get_session", "INVALID_RESPONSE", "response contains no session", null, data)
        }
        val session = Session.fromJson(raw)
        if (session.id.isBlank()) {
            throw ApiException("get_session", "INVALID_RESPONSE", "session id is empty", null, data)
        }
        return session
    }

    /** Deletes a session by id. */
    @Throws(ApiException::class)
    fun deleteSession(sessionId: String?) {
        val fields = LinkedHashMap<String, JsonValue>()
        fields["session_id"] = JsonValue.Str(sessionId ?: "")
        requestData("delete_session", JsonValue.Obj(fields))
    }

    /** Sends a chat message and returns the normalized task result. */
    @Throws(ApiException::class)
    fun chat(message: String?, options: ChatOptions? = null): ChatResult {
        val chatOptions = options ?: ChatOptions()
        val fields = LinkedHashMap<String, JsonValue>()
        fields["message"] = JsonValue.Str(message ?: "")
        fields["wait"] = JsonValue.Bool(chatOptions.wait ?: true)
        chatOptions.sessionId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            fields["session_id"] = JsonValue.Str(it)
        }
        chatOptions.agent?.trim()?.takeIf { it.isNotEmpty() }?.let {
            fields["agent"] = JsonValue.Str(it)
        }
        val data = requestData("chat", JsonValue.Obj(fields))
        var task = Task.fromJson(data["task"])
        var taskId = (data["task_id"] as? JsonValue.Str)?.value ?: ""
        if (taskId.isEmpty()) taskId = task.id
        if (taskId.isEmpty()) {
            throw ApiException("chat", "INVALID_RESPONSE", "chat returned no task id", null, data)
        }
        if (task.id.isEmpty()) task = task.copy(id = taskId)
        return ChatResult(
            sessionId = (data["session_id"] as? JsonValue.Str)?.value ?: "",
            taskId = taskId,
            task = task,
            answer = task.extractAnswer()
        )
    }

    /** Client configuration. */
    data class Options(
        var endpoint: String = DEFAULT_ENDPOINT,
        var appName: String = DEFAULT_APP_NAME,
        var timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        var token: String = ""
    ) {
        fun normalized(): Options {
            val normalizedEndpoint = endpoint.trim().takeIf { it.isNotEmpty() } ?: DEFAULT_ENDPOINT
            val normalizedApp = appName.trim().takeIf { it.isNotEmpty() } ?: DEFAULT_APP_NAME
            val normalizedTimeout = if (timeoutMs <= 0) DEFAULT_TIMEOUT_MS else timeoutMs
            val normalizedToken = token.trim()
            return Options(normalizedEndpoint, normalizedApp, normalizedTimeout, normalizedToken)
        }
    }

    /** Error returned for protocol, transport and service failures. */
    class ApiException(
        val api: String,
        val code: String,
        message: String,
        val status: Int? = null,
        val payload: JsonValue? = null
    ) : Exception(format(api, message, status)) {
        companion object {
            private fun format(api: String, message: String, status: Int?): String {
                val base = "agenthub: ${message}"
                if (status != null) {
                    return if (api.isNotEmpty()) "$base (API $api, status $status)" else "$base (status $status)"
                }
                return if (api.isNotEmpty()) "$base (API $api)" else base
            }
        }
    }

    /** A Z-AgentHub conversation session. */
    data class Session(
        val id: String = "",
        val title: String = "",
        val agent: String = "",
        val createdAt: String = "",
        val updatedAt: String = "",
        val messages: JsonValue = JsonValue.Arr(emptyList())
    ) {
        companion object {
            fun fromJson(node: JsonValue?): Session {
                if (node !is JsonValue.Obj) return Session()
                val messages = node["messages"]
                return Session(
                    id = (node["id"] as? JsonValue.Str)?.value ?: "",
                    title = (node["title"] as? JsonValue.Str)?.value ?: "",
                    agent = (node["agent"] as? JsonValue.Str)?.value ?: "",
                    createdAt = (node["created_at"] as? JsonValue.Str)?.value ?: "",
                    updatedAt = (node["updated_at"] as? JsonValue.Str)?.value ?: "",
                    messages = if (messages is JsonValue.Arr) messages else JsonValue.Arr(emptyList())
                )
            }
        }
    }

    /** Response of `list_sessions`. */
    class SessionList {
        val sessions: MutableList<Session> = ArrayList()
        var count: Int = 0
    }

    /** A Z-AgentHub task record. */
    data class Task(
        val id: String = "",
        val status: String = "",
        val result: JsonValue? = null,
        val errorMessage: String = "",
        val answer: String = ""
    ) {
        fun extractAnswer(): String {
            val nested = ((result as? JsonValue.Obj)?.get("answer") as? JsonValue.Str)?.value
            return nested ?: answer
        }

        companion object {
            fun fromJson(node: JsonValue?): Task {
                if (node !is JsonValue.Obj) return Task()
                val errorMessage = (node["error_message"] as? JsonValue.Str)?.value
                    ?: (node["error"] as? JsonValue.Str)?.value
                    ?: ""
                return Task(
                    id = (node["id"] as? JsonValue.Str)?.value ?: "",
                    status = (node["status"] as? JsonValue.Str)?.value ?: "",
                    result = node["result"],
                    errorMessage = errorMessage,
                    answer = (node["answer"] as? JsonValue.Str)?.value ?: ""
                )
            }
        }
    }

    /** Controls a chat request. */
    data class ChatOptions(
        var sessionId: String? = null,
        var agent: String? = null,
        /** Defaults to `true` when null, matching the Z-AgentHub protocol. */
        var wait: Boolean? = null
    )

    /** Normalized result of a chat call. */
    data class ChatResult(
        val sessionId: String = "",
        val taskId: String = "",
        val task: Task = Task(),
        val answer: String = ""
    )

    /** Transport boundary for LingoFuse calls; mockable in tests. */
    interface Transport {
        @Throws(ApiException::class)
        fun call(apiName: String, payload: JsonValue.Obj, timeoutMs: Long): JsonValue?

        @Throws(ApiException::class)
        fun close()
    }

    /** Production LingoFuse IPC transport. */
    private class LingoFuseTransport(private val appName: String) : Transport {
        override fun call(apiName: String, payload: JsonValue.Obj, timeoutMs: Long): JsonValue {
            val text: String
            try {
                DataHandle(apiName).use { param ->
                    LfIo.writeJson(param, payload)
                    Framework.call(Target.App(appName), param, timeoutMs).use { response ->
                        if (response.size <= 0L) {
                            throw ApiException(apiName, "CALL_TIMEOUT", "API timed out or target unreachable", null, null)
                        }
                        text = LfIo.readString(response)
                    }
                }
            } catch (e: ApiException) {
                throw e
            } catch (e: RuntimeException) {
                throw ApiException(apiName, "CALL_FAILED", e.message ?: e.toString(), null, null)
            }
            return try {
                LfIo.loadsJson(text)
            } catch (e: LingoFuseException) {
                throw ApiException(apiName, "INVALID_RESPONSE", e.message ?: e.toString(), null, null)
            }
        }

        override fun close() {
            try {
                NetworkEvents.clear()
            } catch (_: RuntimeException) {
                // Clear is best-effort during shutdown.
            }
            Framework.exitMainThread()
            Framework.shutdown()
        }

        companion object {
            fun connect(opts: Options): LingoFuseTransport {
                try {
                    Framework.setOption("Quiet", "True")
                    Framework.setOption("ConsoleOutput", "False")
                    Framework.setOption("Wait_Connection_ReadyOk", "True")
                    Framework.setOption("Overlap_Connection", "True")
                    Framework.setOption("Wait_Connection_Timeout", opts.timeoutMs.toString())
                    Framework.resetPrepare()
                    val rc = Framework.prepareClient(opts.endpoint, null)
                    if (rc < 0) {
                        throw ApiException(
                            "", "CONNECT_FAILED",
                            "LF_PrepareClient rejected endpoint ${opts.endpoint} (duplicate address?)",
                            null, null
                        )
                    }
                    val done = Framework.prepareDone()
                    if (done != 1 && !LingoFuseStatus.checkMainThread()) {
                        throw ApiException(
                            "", "CONNECT_FAILED",
                            "LF_PrepareDone returned $done and the main thread is not running",
                            null, null
                        )
                    }
                    return LingoFuseTransport(opts.appName)
                } catch (e: ApiException) {
                    throw e
                } catch (e: RuntimeException) {
                    throw ApiException("", "CONNECT_FAILED", e.message ?: e.toString(), null, null)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_ENDPOINT = "ipc:z_agenthub"
        const val DEFAULT_APP_NAME = "ZAgentHub"
        const val DEFAULT_TIMEOUT_MS = 10_000L

        /** Returns the answer from `result.answer` or the top-level task answer. */
        fun extractAnswer(task: Task?): String = task?.extractAnswer() ?: ""
    }
}