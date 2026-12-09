package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.agents.MasterOrchestrator
import com.example.ai.gateway.AiProviderType
import com.example.ai.gateway.AiRequest
import com.example.ai.gateway.AiResponse
import com.example.ai.gateway.AiTaskType
import com.example.ai.gateway.ProviderAdapter
import com.example.ai.gateway.ProviderCallException
import com.example.ai.gateway.ProviderConfig
import com.example.ai.gateway.ProviderConfigRepository
import com.example.ai.gateway.ProviderTestResult
import com.example.ai.router.IntelligentModelRouter
import com.example.data.model.BuildLogEntry
import com.example.data.model.ProjectMemory
import com.example.data.model.RoutingMode
import com.example.data.model.StudioProject
import com.example.data.model.TargetType
import com.example.data.model.WorkspaceFile
import com.example.ui.theme.StudioThemeMode
import com.example.ui.theme.ThemePreferenceStore
import com.example.workspace.LocalWorkspaceManager
import com.example.workspace.StarterTemplates
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Forge Studio", appName)
    }

    @Test
    fun `theme preference store cycles and persists modes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ThemePreferenceStore(context)
        store.setThemeMode(StudioThemeMode.DARK)
        assertEquals(StudioThemeMode.LIGHT, store.cycleThemeMode())
        assertEquals(StudioThemeMode.SYSTEM, store.cycleThemeMode())

        val reloaded = ThemePreferenceStore(context)
        assertEquals(StudioThemeMode.SYSTEM, reloaded.themeMode.value)
    }

    @Test
    fun `workspace zip export strips env files and redacts secrets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = LocalWorkspaceManager(context, "test_user_zip")
        val secret = "sk-test-secret-99887766"
        val project = StudioProject(id = "proj_1", name = "Demo App", targetType = "WEB", framework = "React")
        val files = listOf(
            WorkspaceFile(id = "f1", projectId = "proj_1", path = "index.html", language = "html", content = "<html><body><h1>Hello</h1></body></html>"),
            WorkspaceFile(id = "f2", projectId = "proj_1", path = ".env", language = "text", content = "API_KEY=$secret"),
            WorkspaceFile(id = "f3", projectId = "proj_1", path = "app.js", language = "javascript", content = "const k='$secret';")
        )
        val logs = listOf(BuildLogEntry(id = "l1", message = "Called with $secret"))
        val zipBytes = manager.exportProjectZipBytes(project, files, ProjectMemory(), logs, listOf(secret))

        val imported = manager.importZipFiles(ByteArrayInputStream(zipBytes))
        assertFalse(imported.any { it.first == ".env" })
        assertTrue(imported.any { it.first == "index.html" })
        assertTrue(imported.any { it.first == "FORGE_MANIFEST.json" })
        val appJs = imported.first { it.first == "app.js" }.second
        assertFalse(appJs.contains(secret))
        assertTrue(appJs.contains("[REDACTED_SECRET]"))
    }

    @Test
    fun `workspace validator detects missing entrypoints invalid json and secret leaks`() {
        val webProject = StudioProject(id = "p_web", name = "Web", targetType = TargetType.WEB.name)
        val badFiles = listOf(
            WorkspaceFile(id = "1", path = "data.json", language = "json", content = "{invalid json"),
            WorkspaceFile(id = "2", path = "config.js", language = "javascript", content = "const k = 'nvapi-abcdefghijklmnopqrstuvwxyz123456';")
        )
        val issues = MasterOrchestrator.validateWorkspaceFiles(webProject, badFiles)
        assertTrue(issues.any { it.filePath == "index.html" })
        assertTrue(issues.any { it.filePath == "data.json" && it.message.contains("Invalid JSON") })
        assertTrue(issues.any { it.filePath == "config.js" && it.message.contains("secret") })

        val validWebFiles = listOf(
            WorkspaceFile(id = "1", path = "index.html", language = "html", content = "<html><body><main>OK</main></body></html>"),
            WorkspaceFile(id = "2", path = "package.json", language = "json", content = "{\"name\":\"ok\"}")
        )
        assertTrue(MasterOrchestrator.validateWorkspaceFiles(webProject, validWebFiles).isEmpty())
    }

    @Test
    fun `model router fails over cleanly with handoff when primary hits 429`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val attemptedModels = mutableListOf<String>()
        var sawHandoffPrompt = false

        val fakeAdapter = object : ProviderAdapter {
            override fun supports(type: AiProviderType) = type == AiProviderType.FIREBASE_AI_LOGIC

            override suspend fun testConnection(config: ProviderConfig, apiKey: String?): ProviderTestResult =
                ProviderTestResult(true, 10L, message = "OK")

            override suspend fun discoverModels(config: ProviderConfig, apiKey: String?): Result<List<String>> =
                Result.success(config.availableModels)

            override suspend fun generateCompletion(
                config: ProviderConfig,
                apiKey: String?,
                request: AiRequest
            ): AiResponse {
                val chosenModel = request.modelOverride ?: config.defaultModel
                attemptedModels.add("${config.id}:$chosenModel")
                if (config.id == "firebase_ai_logic") {
                    throw ProviderCallException(
                        message = "Quota exhausted",
                        statusCode = 429,
                        retryable = true,
                        retryAfterSeconds = 30L
                    )
                }
                if (request.userPrompt.contains("HANDOFF")) {
                    sawHandoffPrompt = true
                }
                return AiResponse(
                    text = "{\"ok\":true}",
                    providerId = config.id,
                    providerName = config.name,
                    modelUsed = chosenModel,
                    latencyMs = 45L
                )
            }
        }

        val repo = ProviderConfigRepository(
            context = context,
            userId = "router_test_user_${System.nanoTime()}",
            adapters = listOf(fakeAdapter)
        )
        repo.saveProvider(
            ProviderConfig(
                id = "backup_built_in",
                name = "Secondary Gemini Pool",
                type = AiProviderType.FIREBASE_AI_LOGIC,
                baseUrl = "firebase://ai-logic",
                defaultModel = "gemini-4-hydrogen",
                availableModels = listOf("gemini-4-hydrogen"),
                enabled = true,
                fallbackEligible = true,
                priority = 2,
                isLowCost = true
            ),
            newApiKey = null
        )

        val router = IntelligentModelRouter(repo)
        val result = router.executeWithFailover(
            taskType = AiTaskType.CODING,
            routingMode = RoutingMode.AUTO,
            preferredProviderId = null,
            preferredModel = null,
            request = AiRequest(
                taskType = AiTaskType.CODING,
                systemPrompt = "System",
                userPrompt = "Generate component"
            ),
            buildHandoffPrompt = { failed, reason, next ->
                "HANDOFF FROM $failed ($reason) TO $next"
            }
        )

        assertTrue(result.isSuccess)
        val routed = result.getOrThrow()
        assertTrue(routed.failoverOccurred)
        assertEquals("backup_built_in", routed.response.providerId)
        assertTrue(sawHandoffPrompt)
        assertTrue(attemptedModels.first().startsWith("firebase_ai_logic"))

        // Primary provider must now be placed in cooldown and excluded from next route plan
        val nextPlan = router.planRoute(AiTaskType.CODING, RoutingMode.AUTO, null, null)
        assertTrue(nextPlan.none { it.selectedProvider.id == "firebase_ai_logic" })
        assertEquals("backup_built_in", nextPlan.first().selectedProvider.id)
    }

    @Test
    fun `eco sustainability starter template passes validator and contains required sections`() {
        val spec = StarterTemplates.findById(StarterTemplates.ECO_SUSTAINABILITY_ID)
        assertTrue(spec != null)
        spec!!
        val project = StudioProject(
            id = "eco_test",
            name = spec.projectName,
            targetType = spec.targetType.name,
            framework = spec.framework
        )
        val workspaceFiles = spec.files.mapIndexed { idx, (path, content) ->
            WorkspaceFile(
                id = "f_$idx",
                projectId = project.id,
                path = path,
                language = LocalWorkspaceManager.inferLanguage(path),
                content = content
            )
        }
        assertTrue(MasterOrchestrator.validateWorkspaceFiles(project, workspaceFiles).isEmpty())

        val html = spec.files.first { it.first == "index.html" }.second
        assertTrue(html.contains("<svg", ignoreCase = true))
        assertTrue(html.contains("Carbon Footprint Calculator"))
        assertTrue(html.contains("Measurable Ecological Impact"))
        assertTrue(html.contains("Certified B Corp"))
        assertTrue(html.contains("1% for the Planet"))
    }
}
