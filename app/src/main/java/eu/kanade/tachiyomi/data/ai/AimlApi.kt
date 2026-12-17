package eu.kanade.tachiyomi.data.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

// ANZ -->
/**
 * AI/ML API (https://aimlapi.com): OpenAI-compatible gateway to many chat models.
 *
 * Endpoints are fixed so the API key is only ever sent to [HOST].
 */
object AimlApi {
    const val ENGINE = "aimlapi"
    const val DISPLAY_NAME = "AI/ML API"
    const val HOST = "api.aimlapi.com"
    const val CHAT_COMPLETIONS_URL = "https://$HOST/v1/chat/completions"
    const val MODELS_URL = "https://$HOST/v1/models"

    /** Cheap model with streaming and tool support. */
    const val DEFAULT_MODEL = "openai/gpt-4o-mini"

    val FALLBACK_MODELS = listOf(
        DEFAULT_MODEL,
        "google/gemini-2.5-flash",
        "deepseek/deepseek-chat",
        "anthropic/claude-haiku-4.5",
    )

    // The catalog also lists image, video, audio and embedding models; only these work with chat/completions.
    private const val CHAT_COMPLETIONS_TYPE = "openai/chat-completions"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Client for AI/ML API calls. Redirects are not followed, so the Authorization header
     * can never be replayed to another host.
     */
    fun httpClient(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Ids of chat models from a `GET /v1/models` response body. */
    fun parseChatModels(body: String): List<String> =
        json.decodeFromString(ModelsResponse.serializer(), body).data
            .filter { it.type == CHAT_COMPLETIONS_TYPE }
            .map { it.id }
            .distinct()

    @Serializable
    private data class ModelsResponse(val data: List<ModelItem> = emptyList())

    @Serializable
    private data class ModelItem(val id: String, val type: String? = null)
}
// ANZ <--
