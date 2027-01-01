package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐ Nothing of ONNX Runtime reports to Microsoft ([Onnx]).
 *
 * ⚠ A PLAIN-JVM test on purpose: the upstream one is Robolectric (it reads the merged manifest through the
 * package manager), and Robolectric's NATIVE runtime does not run on Linux/aarch64 — the phone this fork is
 * built on. The manifest itself is read here as TEXT, which is what the build guard does too.
 */
class OnnxTelemetryJvmTest {

    private val root = File("src/main")

    /** ⚠ The app's own manifest: the provider is removed by name, so the library's part never reaches the merged one. */
    @Test
    fun theLibrarysSenderIsRemovedFromTheManifest() {
        val text = File("src/main/AndroidManifest.xml").readText()
        assertTrue("the provider is named to be removed", "ai.onnxruntime.TelemetryInitializer" in text)
        assertTrue("and removed, not kept", "tools:node=\"remove\"" in text)
    }

    /** ⚠ Android makes [android.app.Application.attachBaseContext] the first call in EVERY process. */
    @Test
    fun everyProcessTurnsItOffFirst() {
        val src = File("src/main/java/com/abrah/nightmare/NightmareApp.kt").readText()
        val attach = src.substringAfter("override fun attachBaseContext").substringAfter("{").trim()
        assertTrue("before the rest of the app: $attach", attach.startsWith("Onnx.telemetryOff()"))
    }

    /** ⭐ The switch is theirs, and it is a pair. */
    @Test
    fun theSwitchIsTheirs() {
        val set = mutableMapOf<String, String>()
        Onnx.telemetryOff { k, v -> set[k] = v }
        assertEquals(mapOf("ORT_DISABLE_TELEMETRY" to "1"), set)
        assertTrue(Onnx.isOff)
        Onnx.telemetryOff { _, _ -> error("refused") }
        assertFalse("not said to be off when it is not", Onnx.isOff)
        // ⚠ Put it back: the other tests in this JVM read [Onnx.isOff].
        Onnx.telemetryOff { _, _ -> }
    }

    /** ⚠ An environment made past [Onnx.env] would skip its switch. */
    @Test
    fun nobodyMakesAnEnvironmentPastIt() {
        val past = File("src").listFiles()!!.filter { !it.name.startsWith("test") && !it.name.startsWith("androidTest") }
            .flatMap { it.walkTopDown().filter { f -> f.extension == "kt" || f.extension == "java" } }
            .filter { it.name != "Onnx.kt" && "OrtEnvironment.getEnvironment" in it.readText() }.map { it.name }
        assertEquals(emptyList<String>(), past)
    }

    /** ⚠ The build guard: a merged manifest that holds the library's part stops the build. */
    @Test
    fun theBuildStopsOnAMergedManifestWithIt() {
        val gradle = File("build.gradle.kts").readText()
        assertTrue("the merged manifest is read", "MERGED_MANIFEST" in gradle)
        assertTrue("and the library's name is looked for", "ai.onnxruntime" in gradle)
        assertTrue("and the build stops", "GradleException" in gradle)
    }

    /** ⭐ The manifest names the app's own Application, so the switch happens at all. */
    @Test
    fun theAppIsTheApplicationsOwn() {
        val text = root.resolve("AndroidManifest.xml").readText()
        assertTrue("the application class is named", "android:name=\".NightmareApp\"" in text)
    }
}
