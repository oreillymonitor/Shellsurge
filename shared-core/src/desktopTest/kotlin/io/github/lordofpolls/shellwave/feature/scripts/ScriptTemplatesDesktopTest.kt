package io.github.lordofpolls.shellwave.feature.scripts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptTemplatesDesktopTest {

    @Test
    fun catalogueHasExpectedTemplatesAndRoundTripsParams() {
        assertEquals(6, ScriptTemplates.ALL.size)
        val names = ScriptTemplates.ALL.map { it.name }
        assertTrue("Disk space" in names)
        assertTrue("Restart a systemd service" in names)

        val restart = ScriptTemplates.ALL.first { it.name == "Restart a systemd service" }
        val restartEntity = restart.toEntity()
        assertEquals(ScriptMode.CAPTURE.name, restartEntity.mode)
        assertTrue(restartEntity.confirmBeforeRun)
        val decodedRestart = decodeParams(restartEntity.paramsJson)
        assertEquals(listOf(ScriptParam("service", ParamType.TEXT, "Service name")), decodedRestart)

        val mixed = listOf(
            ScriptParam("env", ParamType.CHOICE, "Environment", choices = listOf("dev", "prod")),
            ScriptParam("token", ParamType.SECRET, "API token"),
        )
        assertEquals(mixed, decodeParams(encodeParams(mixed)))
        assertEquals(emptyList<ScriptParam>(), decodeParams("not-json"))
    }
}
