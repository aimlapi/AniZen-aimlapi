package mihon.core.migration.migrations

import eu.kanade.domain.ai.AiPreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.Preference

// ANZ -->
class KeepGeminiAiEngineMigrationTest {

    private fun preferences(engineSet: Boolean, geminiKey: String): Pair<AiPreferences, Preference<String>> {
        val engine = mockk<Preference<String>>(relaxed = true) { every { isSet() } returns engineSet }
        val key = mockk<Preference<String>> { every { get() } returns geminiKey }
        val aiPreferences = mockk<AiPreferences> {
            every { aiEngine() } returns engine
            every { geminiApiKey() } returns key
        }
        return aiPreferences to engine
    }

    @Test
    fun `AI-ML API is the default provider when none was chosen`() {
        assertEquals("aimlapi", AiPreferences(InMemoryPreferenceStore()).aiEngine().get())
    }

    @Test
    fun `existing Gemini setup on the old default keeps Gemini`() {
        val (aiPreferences, engine) = preferences(engineSet = false, geminiKey = "gemini-key")

        KeepGeminiAiEngineMigration.keepGemini(aiPreferences)

        verify(exactly = 1) { engine.set("gemini") }
    }

    @Test
    fun `explicit provider choice is left alone`() {
        val (aiPreferences, engine) = preferences(engineSet = true, geminiKey = "gemini-key")

        KeepGeminiAiEngineMigration.keepGemini(aiPreferences)

        verify(exactly = 0) { engine.set(any()) }
    }

    @Test
    fun `fresh install without a Gemini key gets the new default`() {
        val (aiPreferences, engine) = preferences(engineSet = false, geminiKey = "")

        KeepGeminiAiEngineMigration.keepGemini(aiPreferences)

        verify(exactly = 0) { engine.set(any()) }
    }
}
// ANZ <--
