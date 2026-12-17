package eu.kanade.tachiyomi.data.ai

import android.content.Context
import eu.kanade.domain.ai.AiPreferences
import eu.kanade.tachiyomi.network.NetworkHelper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

// ANZ -->
class AimlApiTest {

    private val aimlKey = "test-aimlapi-key"
    private val openrouterKey = "test-openrouter-key"

    private val catalog = """
        {"data":[
          {"id":"openai/gpt-4o-mini","type":"openai/chat-completions","info":{"name":"GPT-4o Mini"}},
          {"id":"openai/gpt-4o-mini","type":"openai/responses"},
          {"id":"flux/schnell","type":"image"},
          {"id":"anthropic/claude-haiku-4.5","type":"anthropic/messages"},
          {"id":"anthropic/claude-haiku-4.5","type":"openai/chat-completions"},
          {"id":"text-embedding-3-small","type":"openai/embeddings"}
        ]}
    """.trimIndent()

    private class Recorder : Interceptor {
        val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf())
        var body: String = """{"data":[]}"""
        var contentType = "application/json"

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            requests += request
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody(contentType.toMediaType()))
                .build()
        }
    }

    private fun aiManager(recorder: Recorder, vararg prefs: InMemoryPreference<*>): AiManager {
        val client = OkHttpClient.Builder().addInterceptor(recorder).build()
        val networkHelper = mockk<NetworkHelper> { every { this@mockk.client } returns client }
        val store = InMemoryPreferenceStore(
            sequenceOf(
                InMemoryPreference("aimlapi_api_key", aimlKey, ""),
                InMemoryPreference("openrouter_api_key", openrouterKey, ""),
                *prefs,
            ),
        )
        return AiManager(
            context = mockk<Context>(relaxed = true),
            networkHelper = networkHelper,
            aiPreferences = AiPreferences(store),
            extensionManager = mockk(relaxed = true),
            sourceManager = mockk(relaxed = true),
            getLibraryAnime = mockk(relaxed = true),
            json = Json { ignoreUnknownKeys = true },
        )
    }

    @Test
    fun `parseChatModels keeps only chat-completions models without duplicates`() {
        assertEquals(
            listOf("openai/gpt-4o-mini", "anthropic/claude-haiku-4.5"),
            AimlApi.parseChatModels(catalog),
        )
    }

    @Test
    fun `endpoints use https on the exact AI-ML API host`() {
        for (url in listOf(AimlApi.CHAT_COMPLETIONS_URL, AimlApi.MODELS_URL)) {
            val parsed = java.net.URI(url)
            assertEquals("https", parsed.scheme)
            assertEquals("api.aimlapi.com", parsed.host)
        }
    }

    @Test
    fun `model list is fetched from api aimlapi com with the AI-ML API key`() = runTest {
        val recorder = Recorder().apply { body = catalog }

        val models = aiManager(recorder).fetchAvailableModels(AimlApi.ENGINE)

        assertEquals(listOf("openai/gpt-4o-mini", "anthropic/claude-haiku-4.5"), models)
        val request = recorder.requests.single()
        assertEquals("https://api.aimlapi.com/v1/models", request.url.toString())
        assertEquals("Bearer $aimlKey", request.header("Authorization"))
    }

    @Test
    fun `chat requests go to api aimlapi com with the selected model`() = runTest {
        val recorder = Recorder().apply {
            contentType = "text/event-stream"
            body = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n"
        }
        val manager = aiManager(
            recorder,
            InMemoryPreference("enable_ai", true, false),
            InMemoryPreference("ai_engine", AimlApi.ENGINE, "gemini"),
            InMemoryPreference("aimlapi_model", "google/gemini-2.5-flash", AimlApi.DEFAULT_MODEL),
        )

        manager.getStatisticsAnalysisStream("watched 3 shows").toList()

        val request = recorder.requests.single()
        assertEquals("https://api.aimlapi.com/v1/chat/completions", request.url.toString())
        assertEquals("Bearer $aimlKey", request.header("Authorization"))
        val buffer = okio.Buffer().also { request.body!!.writeTo(it) }
        assertTrue(buffer.readUtf8().contains("\"model\":\"google/gemini-2.5-flash\""))
    }

    @Test
    fun `AI-ML API key is not sent when another provider is selected`() = runTest {
        val recorder = Recorder()
        val manager = aiManager(
            recorder,
            InMemoryPreference("enable_ai", true, false),
            InMemoryPreference("ai_engine", "openrouter", "gemini"),
        )

        manager.fetchAvailableModels("openrouter")
        manager.getStatisticsAnalysisStream("watched 3 shows").toList()

        assertEquals(2, recorder.requests.size)
        for (request in recorder.requests) {
            assertFalse(request.url.host.contains("aimlapi"))
            assertEquals("Bearer $openrouterKey", request.header("Authorization"))
        }
    }

    @Test
    fun `AI-ML API client does not replay the key to another host on redirect`() {
        val otherHostHits = AtomicInteger()
        val other = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val origin = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            runCatching {
                other.accept().use { socket ->
                    otherHostHits.incrementAndGet()
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
            }
        }
        thread(isDaemon = true) {
            origin.accept().use { socket ->
                socket.getInputStream().bufferedReader().let { reader ->
                    while (reader.readLine()?.isNotEmpty() == true) Unit
                }
                val location = "http://localhost:${other.localPort}/v1/models"
                socket.getOutputStream().write(
                    "HTTP/1.1 302 Found\r\nLocation: $location\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(),
                )
            }
        }

        val request = Request.Builder()
            .url("http://127.0.0.1:${origin.localPort}/v1/models")
            .header("Authorization", "Bearer $aimlKey")
            .build()
        val code = AimlApi.httpClient(OkHttpClient()).newCall(request).execute().use { it.code }

        assertEquals(302, code)
        assertEquals(0, otherHostHits.get())
        origin.close()
        other.close()
    }
}
// ANZ <--
