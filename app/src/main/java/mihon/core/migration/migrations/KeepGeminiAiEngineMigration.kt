package mihon.core.migration.migrations

import eu.kanade.domain.ai.AiPreferences
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext

// ANZ -->
/**
 * The default AI provider used to be Gemini. Users who set up a Gemini key without ever saving a
 * provider choice relied on that default, so store it explicitly before the new default applies.
 */
class KeepGeminiAiEngineMigration : Migration {
    override val version: Float = Migration.ALWAYS

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val aiPreferences = migrationContext.get<AiPreferences>() ?: return false
        keepGemini(aiPreferences)
        return true
    }

    companion object {
        fun keepGemini(aiPreferences: AiPreferences) {
            val engine = aiPreferences.aiEngine()
            if (!engine.isSet() && aiPreferences.geminiApiKey().get().isNotBlank()) {
                engine.set("gemini")
            }
        }
    }
}
// ANZ <--
