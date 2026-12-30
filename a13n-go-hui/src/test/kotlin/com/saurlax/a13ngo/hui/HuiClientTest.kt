package com.saurlax.a13ngo.hui

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HuiClientTest {
    @Test
    fun threadsFiltersToOrdinaryThreadsAndSendsApiKey() = withServer { server ->
        server.respondWith { request ->
            assertEquals("GET", request.method)
            assertEquals("/api/threads", request.path)
            assertEquals("limit=30", request.query)
            assertEquals("Bearer test-key", request.authorization)
            Response(200, """
                {"threads":[
                    {"thread_id":"ordinary-1","role":"ordinary","title":"Chat"},
                    {"thread_id":"shared-1","role":"shared","title":"Shared"},
                    {"thread_id":"missing-role","title":"Not a conversation"}
                ]}
            """.trimIndent())
        }

        val threads = runSuspend { HuiClient(server.endpoint("test-key")).threads() }

        assertEquals(listOf(HuiThread("ordinary-1", "Chat")), threads)
    }

    @Test
    fun transcriptProjectsMessagesAndFailuresInPositionOrder() = withServer { server ->
        server.respondWith { request ->
            assertEquals("GET", request.method)
            assertEquals("/api/threads/thread-1/transcript", request.path)
            assertEquals("limit=50", request.query)
            Response(200, """
                {
                  "entries": [
                    {
                      "position": 2,
                      "parts": [
                        {
                          "kind": "assistant",
                          "text": "answer",
                          "text_truncated": true,
                          "citations": [{"sources":[{"title":"Docs","url":"https://docs.example.test/answer"}]}]
                        },
                        {"kind":"thinking","text":"reasoning","duration_ms":123},
                        {"kind":"tool_call","tool_name":"shell","value":{"command":"ls","path":"/tmp"}},
                        {"kind":"tool_result","tool_name":"shell","text":"exit 1","duration_ms":45,"value":{"exit_code":1}}
                      ],
                      "failures": [{"id":"failure-1","message":"tool failed"}]
                    },
                    {"position":1,"parts":[{"kind":"user","text":"question"}]}
                  ],
                  "boundary_entries": [
                    {"position":2,"parts":[{"kind":"assistant","text":"duplicate"}]}
                  ]
                }
            """.trimIndent())
        }

        val messages = runSuspend { HuiClient(server.endpoint()).transcript("thread-1") }

        assertEquals(
            listOf(
                HuiMessage("1:0", true, HuiContent.Text("question")),
                HuiMessage(
                    "2:0",
                    false,
                    HuiContent.Text(
                        "answer",
                        truncated = true,
                        sources = listOf(HuiLink("Docs", "https://docs.example.test/answer")),
                    ),
                ),
                HuiMessage("2:1", false, HuiContent.Thinking("reasoning", 123)),
                HuiMessage(
                    "2:2",
                    false,
                    HuiContent.Tool(
                        name = "shell",
                        summary = "ls",
                        arguments = "{\"command\":\"ls\",\"path\":\"/tmp\"}",
                    ),
                ),
                HuiMessage(
                    "2:3",
                    false,
                    HuiContent.Tool(name = "shell", output = "exit 1", outcome = "failed", durationMs = 45),
                ),
                HuiMessage("failure:failure-1", false, HuiContent.Text("tool failed")),
            ),
            messages,
        )
    }

    @Test
    fun awaitOperationPollsUntilSuccess() = withServer { server ->
        var polls = 0
        server.respondWith { request ->
            assertEquals("GET", request.method)
            assertEquals("/api/operations/receipt-1", request.path)
            polls++
            if (polls == 1) Response(200, """{"status":"preparing"}""")
            else Response(200, """{"status":"succeeded"}""")
        }

        runSuspend { HuiClient(server.endpoint()).awaitOperation("receipt-1") }

        assertEquals(2, polls)
    }

    @Test
    fun awaitOperationThrowsTerminalFailure() = withServer { server ->
        var polls = 0
        server.respondWith { request ->
            assertEquals("GET", request.method)
            assertEquals("/api/operations/receipt-2", request.path)
            polls++
            if (polls == 1) Response(200, """{"status":"running"}""")
            else Response(200, """{"status":"failed","failure":{"message":"operation failed"}}""")
        }

        val exception = assertFailsWith<IOException> {
            runSuspend { HuiClient(server.endpoint()).awaitOperation("receipt-2") }
        }

        assertEquals("operation failed", exception.message)
        assertEquals(2, polls)
    }

    @Test
    fun transcriptProjectsSerializedMediaJsonToUrlAndMediaType() = withServer { server ->
        server.respondWith {
            Response(200, """
                {"entries":[{"position":1,"parts":[
                  {"kind":"media","text":"{\"url\":\"https://cdn.example.test/image.png\",\"media_type\":\"image/png\"}"},
                  {"kind":"media","text":"{\"media_type\":\"audio/mpeg\"}"}
                ]}]}
            """.trimIndent())
        }

        val messages = runSuspend { HuiClient(server.endpoint()).transcript("thread-1") }

        assertEquals(
            listOf(
                HuiMessage("1:0", true, HuiContent.Text("https://cdn.example.test/image.png")),
                HuiMessage("1:1", true, HuiContent.Text("audio/mpeg")),
            ),
            messages,
        )
    }

    @Test
    fun createAndSubmitUseExpectedPathsAndJsonBodies() = withServer { server ->
        server.respondWith { request ->
            when {
                request.method == "POST" && request.path == "/api/threads" -> {
                    Response(200, """{"thread_id":"created","title":"New chat"}""")
                }

                request.method == "POST" && request.path == "/api/threads/thread%2Fwith%20space/submit" -> {
                    Response(200, """{"receipt_id":"receipt-1"}""")
                }

                else -> Response(404, "{}")
            }
        }

        val client = HuiClient(server.endpoint())
        val created = runSuspend { client.create() }
        val receipt = runSuspend { client.submit("thread/with space", "hello \"world\"") }

        assertEquals(HuiThread("created", "New chat"), created)
        assertEquals("receipt-1", receipt)
        assertEquals(listOf("POST /api/threads" to "{}", "POST /api/threads/thread%2Fwith%20space/submit" to "{\"parts\":[\"hello \\\"world\\\"\"]}"), server.requests)
    }

    @Test
    fun historyKeepsOlderPinsAndDeduplicatesActiveRows() = withServer { server ->
        server.respondWith { request ->
            val pin = """{"thread":{"thread_id":"p","metadata_version":4,"pinned":true}}"""
            val waiting = """{"thread":{"thread_id":"w","unread":true,"completion":{"version":7}},"pending_decision":{},"active_worker_count":2}"""
            val active = """{"thread":{"thread_id":"a","root_activity":{"state":"running"}}}"""
            Response(200, when {
                request.query?.contains("query=a%20%26%20b") != true -> error("Missing search filter")
                request.query.contains("cursor=next%2Fpin") -> """{"rows":[$pin]}"""
                request.query.contains("pinned=true") -> """{"rows":[],"next_cursor":"next/pin"}"""
                !request.query.contains("include_pending=true") -> error("Missing pending conversations")
                else -> """{"active_rows":[$active],"pending_rows":[$waiting],"rows":[$active,$waiting],"next_cursor":"more"}"""
            })
        }
        val page = runSuspend { HuiClient(server.endpoint()).history(null, "a & b") }
        assertEquals(listOf("p", "a", "w"), page.items.map { it.id })
        assertEquals(4, page.items.first().version)
        assertEquals(true, page.items[1].active)
        val waiting = requireNotNull(page.items.last().history)
        assertEquals(true, waiting.pending)
        assertEquals(2, waiting.activeWorkers)
        assertEquals(true, waiting.unread)
        assertEquals(7L, waiting.completionVersion)
        assertEquals("more", page.next)
    }

    @Test
    fun workspaceWritesPreserveConflictAndAcceptEmptySuccess() = withServer { server ->
        server.respondWith { request ->
            if (request.method == "PATCH") Response(409, "{}") else Response(204, "")
        }
        val client = HuiClient(server.endpoint())
        val error = assertFailsWith<HuiRequestException> {
            runSuspend { client.workspaceRequest("/api/example", "PATCH", "{}") }
        }
        assertEquals(409, error.status)
        assertEquals("", runSuspend { client.workspaceRequest("/api/example", "DELETE", null) })
        assertEquals(listOf("PATCH /api/example", "DELETE /api/example"), server.requests.map { it.first })
    }

    @Test
    fun metadataConflictIsNotRetriedAndModelResetSendsExplicitNull() = withServer { server ->
        server.respondWith { request ->
            if (request.path.endsWith("/metadata")) Response(409, "{}")
            else Response(200, """{"thread_id":"t","configuration":{"version":12}}""")
        }
        val client = HuiClient(server.endpoint())
        val error = assertFailsWith<HuiRequestException> {
            runSuspend { client.edit("t", 3, HuiEdit.Rename, "New title") }
        }
        assertEquals(409, error.status)
        val updated = runSuspend { client.edit("t", 11, HuiEdit.Model, null) }
        assertEquals(12, updated.configurationVersion)
        assertEquals(listOf(
            "PATCH /api/threads/t/metadata" to """{"expected_version":3,"patch":{"title":"New title"}}""",
            "PATCH /api/threads/t/configuration" to """{"expected_version":11,"patch":{"default_model_id":null}}""",
        ), server.requests)
    }

    @Test
    fun modelControlsPreserveBooleanAndNamedLevelsAndClearExplicitly() = withServer { server ->
        server.respondWith { request ->
            if (request.path == "/api/selectors") Response(200, """
                {"models":[{"model_id":"m","name":"Sample","thinking":{"default_value":false,
                  "options":[{"value":null,"label":"Default"},{"value":false,"label":"Off"},
                  {"value":"high","label":"High","disabled_reason":"Unavailable"}]},
                  "fast":{"supported":true,"state":"off","ultrafast_supported":false}}]}
            """.trimIndent())
            else Response(200, """{"thread_id":"t","configuration":{"version":9,"model_controls":{"thinking":false,"fast":true}}}""")
        }
        val client = HuiClient(server.endpoint())
        runSuspend {
            val options = requireNotNull(client.catalog().models.single().options)
            assertEquals("false", options.defaultEffort)
            assertEquals(listOf("false", "high"), options.efforts.map { it.value })
            assertEquals("Unavailable", options.efforts.last().disabled)
            assertEquals(true, options.fast)
            assertEquals(false, options.ultra)
            val thread = client.create("m", controls = HuiControls("false", "true"))
            assertEquals(HuiControls("false", "true"), thread.controls)
            client.setControls("t", 9, HuiControls("high", "false", "standard"))
            client.setControls("t", 10, HuiControls())
            client.edit("t", 11, HuiEdit.Agent, "agent-other")
        }
        assertEquals(listOf(
            "POST /api/threads" to """{"defaults":{"default_model_id":"m","model_controls":{"thinking":false,"fast":true}}}""",
            "PATCH /api/threads/t/configuration" to """{"expected_version":9,"patch":{"model_controls":{"thinking":"high","fast":false,"reasoning_mode":"standard"}}}""",
            "PATCH /api/threads/t/configuration" to """{"expected_version":10,"patch":{"model_controls":{}}}""",
            "PATCH /api/threads/t/configuration" to """{"expected_version":11,"patch":{"agent_id":"agent-other","default_model_id":null}}""",
        ), server.requests.drop(1))
    }

    @Test
    fun activeReceiptIsExposedOnlyWhenCancellationIsAvailable() = withServer { server ->
        server.respondWith { request ->
            val allowed = if (request.path.endsWith("/allowed")) """["cancel"]""" else """["wait"]"""
            Response(200, """{"thread":{"thread_id":"t","root_activity":{"state":"running","receipt_id":"r"}},"available_actions":$allowed}""")
        }
        val client = HuiClient(server.endpoint())
        assertEquals(null, runSuspend { client.detail("waiting") }.receipt)
        assertEquals("r", runSuspend { client.detail("allowed") }.receipt)
    }

    @Test
    fun attachmentsKeepTheirOrderAndCanBeSentWithoutText() = withServer { server ->
        server.respondWith { Response(200, """{"receipt_id":"run"}""") }
        val client = HuiClient(server.endpoint())
        runSuspend { client.submit("thread", "", listOf("file1", "file2")) }
        assertEquals("""{"parts":[{"attachment_id":"file1"},{"attachment_id":"file2"}]}""", server.requests.single().second)
    }

    @Test
    fun filePreviewRejectsDifferentResolvedPathAndChecksRevision() = withServer { server ->
        server.respondWith { request ->
            assertEquals("path=%2Fwork%2Fsample.txt&expected_revision=r%2B1", request.query)
            Response(200, """{"resolved_path":"/other.txt","presentation":"text","text":"different file"}""")
        }
        val error = assertFailsWith<HuiRequestException> {
            runSuspend { HuiClient(server.endpoint()).preview(HuiFile("/work/sample.txt", "file", "r+1", 12)) }
        }
        assertEquals(409, error.status)
    }

    @Test
    fun gitChangesExcludeOtherDirectoriesAndCrossBoundaryRenames() = withServer { server ->
        server.respondWith { request ->
            if (request.path.endsWith("/repository")) {
                Response(200, """{"state":"repository","path":"/repo/src","repository":{"root":"/repo"}}""")
            } else Response(200, """
                {"repository":{"root":"/repo","branch":"main"},"revision":"rev","entries":[
                    {"kind":"untracked","path":"src2/file.txt"},
                    {"kind":"tracked","path":"src/new","original_path":"other/old","index_status":"R","worktree_status":"."},
                    {"kind":"tracked","path":"src/both","index_status":"M","worktree_status":"M"}
                ]}
            """.trimIndent())
        }
        val page = runSuspend { HuiClient(server.endpoint()).directory(HuiFile("/repo/src", "changes"), 0, null) }
        assertEquals(listOf("src/both" to "staged", "src/both" to "unstaged"), page.items.map { it.path to it.kind })
    }

    @Test
    fun changedProjectPermissionsBlockSetupBeforeKeyStorage() = withServer { server ->
        var environment = "sandbox"
        server.respondWith { request ->
            if (request.path == "/api/projects") {
                Response(200, """[{"project_id":"project","defaults":{"environment_profile":"$environment"}}]""")
            } else setupResponse(request)
        }
        val plan = runSuspend { HuiClient(server.endpoint()).testPlan() }
        assertEquals("environment-native", plan.environment)
        assertEquals("sandbox", plan.projectEnvironment)
        environment = "environment-native"
        assertFailsWith<IllegalStateException> { runSuspend { plan.publish("example") {} } }
        assertEquals(emptyList(), server.requests.filter { it.first in listOf("PUT /api/auth/keys", "POST /api/setup/apply") })
    }

    @Test
    fun retryAfterFailedApplyReusesSavedKey() = withServer { server ->
        var attempts = 0
        server.respondWith { request ->
            if (request.path == "/api/setup/apply" && ++attempts == 1) Response(503, "{}")
            else setupResponse(request)
        }
        val plan = runSuspend { HuiClient(server.endpoint()).testPlan() }
        var saved = 0
        assertFailsWith<HuiRequestException> { runSuspend { plan.publish("test-secret") { saved++ } } }
        runSuspend { plan.publish(null) { saved++ } }
        assertEquals(1, saved)
        assertEquals(2, attempts)
        assertEquals(listOf("PUT /api/auth/keys"), server.requests.filter { "test-secret" in it.second }.map { it.first })
    }

    private suspend fun HuiClient.testPlan() = prepareSetup(providers().single(), "test", null, null, true)

    private fun setupResponse(request: Request) = when (request.path) {
        "/api/models/choices" -> Response(200, """{"connections":[{"id":"test","label":"Test","authentication":"api_key"}]}""")
        "/api/setup" -> Response(200, """{"needed":true,"draft_scope":"current","default_project":"project","environment_profile":"environment-native"}""")
        "/api/projects" -> Response(200, """[{"project_id":"project","defaults":{}}]""")
        "/api/setup/preview" -> Response(200, """{"agent_id":"agent-primary","files":{"config":"preview"}}""")
        "/api/setup/apply" -> Response(200, """{"completed":true}""")
        "/api/auth/keys", "/api/models/prepare" -> Response(200, "{}")
        else -> Response(404, "{}")
    }

    @Test
    fun nonSuccessResponseThrowsHuiRequestExceptionWithStatus() = withServer { server ->
        server.respondWith { Response(503, "{\"error\":\"unavailable\"}") }

        val exception = assertFailsWith<HuiRequestException> {
            runSuspend { HuiClient(server.endpoint()).threads() }
        }

        assertEquals(503, exception.status)
        assertEquals("HUI request failed with HTTP 503", exception.message)
    }
}

private data class Request(
    val method: String,
    val path: String,
    val query: String?,
    val authorization: String?,
    val body: String,
)

private data class Response(val status: Int, val body: String)

private class TestServer : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var responder: (Request) -> Response = { Response(404, "{}") }
    val requests = mutableListOf<Pair<String, String>>()

    init {
        server.createContext("/") { exchange ->
            val request = Request(
                method = exchange.requestMethod,
                path = exchange.requestURI.rawPath,
                query = exchange.requestURI.rawQuery,
                authorization = exchange.requestHeaders.getFirst("Authorization"),
                body = exchange.requestBody.use { it.readBytes().toString(StandardCharsets.UTF_8) },
            )
            requests += request.method + " " + request.path to request.body
            val response = responder(request)
            val bytes = response.body.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(response.status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    fun endpoint(apiKey: String? = null): HuiEndpoint = HuiEndpoint(
        "http://127.0.0.1:${server.address.port}",
        apiKey,
    )

    fun respondWith(responder: (Request) -> Response) {
        this.responder = responder
    }

    override fun close() {
        server.stop(0)
    }
}

private inline fun <T> withServer(block: (TestServer) -> T): T = TestServer().use(block)

private fun <T> runSuspend(block: suspend () -> T): T = runBlocking { block() }
