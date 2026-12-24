package z_agenthub

import lingofuse.JsonValue
import java.util.ArrayDeque
import java.util.ArrayList

/** Plain-Kotlin protocol self-test; runs without an external test framework. */
object ProtocolSelfTest {

    private class MockTransport : ZAgentHubClient.Transport {
        val apis: MutableList<String> = ArrayList()
        val payloads: MutableList<JsonValue.Obj> = ArrayList()
        val replies: ArrayDeque<JsonValue> = ArrayDeque()
        var closed: Boolean = false

        override fun call(apiName: String, payload: JsonValue.Obj, timeoutMs: Long): JsonValue {
            apis.add(apiName)
            payloads.add(payload)
            if (replies.isEmpty()) throw RuntimeException("no mock reply")
            return replies.removeFirst()
        }

        override fun close() {
            closed = true
        }
    }

    private fun reply(text: String): JsonValue = JsonValue.parse(text)

    private fun check(condition: Boolean, message: String) {
        if (!condition) throw AssertionError(message)
    }

    private fun testOptions(): ZAgentHubClient.Options =
        ZAgentHubClient.Options(endpoint = "  ", appName = "", timeoutMs = 0L, token = "  secret  ")

    private fun str(node: JsonValue?, field: String): String? =
        ((node as? JsonValue.Obj)?.get(field) as? JsonValue.Str)?.value

    private fun testOptionsDefaults() {
        val client = ZAgentHubClient(testOptions())
        check(client.options.endpoint == ZAgentHubClient.DEFAULT_ENDPOINT, "default endpoint")
        check(client.options.appName == ZAgentHubClient.DEFAULT_APP_NAME, "default app")
        check(client.options.timeoutMs == ZAgentHubClient.DEFAULT_TIMEOUT_MS, "default timeout")
        check(client.options.token == "secret", "trimmed token")
    }

    private fun testServiceInfoAndToken() {
        val mock = MockTransport()
        mock.replies.add(reply("{\"name\":\"Z-AgentHub\",\"version\":\"1.1.1\",\"apis\":[1,2]}"))
        mock.replies.add(reply("{\"ok\":true,\"data\":{}}"))
        val client = ZAgentHubClient(testOptions(), mock)
        val info = client.serviceInfo()
        check(str(info, "name") == "Z-AgentHub", "service name")
        check(mock.apis == listOf("service_info"), "api recorded")
        check(str(mock.payloads[0], "token") == "secret", "token injected")

        val custom = JsonValue.Obj(linkedMapOf("token" to JsonValue.Str("caller")))
        client.callRaw("echo", custom)
        check(str(mock.payloads[1], "token") == "caller", "caller token preserved")
    }

    private fun testEnvelopeAndErrors() {
        val mock = MockTransport()
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"ok\":true,\"pid\":7}}"))
        mock.replies.add(reply("{\"ok\":false,\"status\":503,\"error\":\"busy\"}"))
        mock.replies.add(reply("{\"data\":{}}"))
        val client = ZAgentHubClient(testOptions(), mock)
        check((client.health()["pid"] as JsonValue.Num).asLong() == 7L, "unwrapped data")
        try {
            client.manifest()
            throw AssertionError("expected API_ERROR")
        } catch (e: ZAgentHubClient.ApiException) {
            check(e.code == "API_ERROR" && e.status == 503, "api error mapping")
            check(e.message!!.contains("busy"), "error message")
        }
        try {
            client.tools()
            throw AssertionError("expected INVALID_RESPONSE")
        } catch (e: ZAgentHubClient.ApiException) {
            check(e.code == "INVALID_RESPONSE", "missing ok mapping")
        }
    }

    private fun testSessionLifecycle() {
        val mock = MockTransport()
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"session\":{\"id\":\"s1\",\"title\":\"t\",\"agent\":\"default\"}}}"))
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"session\":{\"id\":\"s1\",\"title\":\"t\"}}}"))
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"sessions\":[{\"id\":\"s1\"}],\"count\":0}}"))
        mock.replies.add(reply("{\"ok\":true,\"data\":{}}"))
        val client = ZAgentHubClient(testOptions(), mock)
        val created = client.createSession("t", " ")
        check(created.id == "s1" && created.agent == "default", "session create")
        check(str(mock.payloads[0], "agent") == "default", "empty agent defaults")
        check(client.getSession("s1").id == "s1", "session get")
        val listed = client.listSessions(100)
        check(listed.count == 1 && listed.sessions[0].id == "s1", "session list")
        client.deleteSession("s1")
        check(mock.apis[3] == "delete_session", "session delete")
    }

    private fun testChatNormalization() {
        val mock = MockTransport()
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"session_id\":\"s9\",\"task\":{\"id\":\"tk1\",\"status\":\"done\",\"result\":{\"answer\":\"hello\"}}}}"))
        val client = ZAgentHubClient(testOptions(), mock)
        val result = client.chat("hi", ZAgentHubClient.ChatOptions(sessionId = "s9"))
        check(result.taskId == "tk1" && result.answer == "hello", "chat answer")
        check(result.sessionId == "s9", "chat session")
        check((mock.payloads[0]["wait"] as JsonValue.Bool).value, "wait defaults true")

        val nested = ZAgentHubClient.Task(answer = "top", result = reply("{\"answer\":\"nested\"}"))
        check(nested.extractAnswer() == "nested", "nested answer preferred")
    }

    private fun testCloseIsIdempotent() {
        val mock = MockTransport()
        val client = ZAgentHubClient(testOptions(), mock)
        client.close()
        client.close()
        check(mock.closed, "transport closed")
    }

    private fun testInvalidArguments() {
        val mock = MockTransport()
        val client = ZAgentHubClient(testOptions(), mock)
        try {
            client.callRaw("   ")
            throw AssertionError("expected INVALID_ARGUMENT")
        } catch (e: ZAgentHubClient.ApiException) {
            check(e.code == "INVALID_ARGUMENT", "empty api rejected")
        }
    }

    private fun testChatMissingTaskId() {
        val mock = MockTransport()
        mock.replies.add(reply("{\"ok\":true,\"data\":{\"session_id\":\"s9\",\"task\":{\"status\":\"done\"}}}"))
        val client = ZAgentHubClient(testOptions(), mock)
        try {
            client.chat("hi")
            throw AssertionError("expected INVALID_RESPONSE")
        } catch (e: ZAgentHubClient.ApiException) {
            check(e.code == "INVALID_RESPONSE", "missing task id rejected")
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        testOptionsDefaults()
        testServiceInfoAndToken()
        testEnvelopeAndErrors()
        testSessionLifecycle()
        testChatNormalization()
        testCloseIsIdempotent()
        testInvalidArguments()
        testChatMissingTaskId()
        println("ProtocolSelfTest: 8 passed")
    }
}