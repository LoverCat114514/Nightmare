package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ The PURE half of [LoraKohya], on a plain JVM.
 *
 * ⚠⚠ [LoraKohyaTest] (upstream) covers the same ground and the file rewrite, but it needs `org.json`, and
 * `org.json` on the unit-test classpath is the Android STUB: it throws. Robolectric supplies the real one, and
 * Robolectric's native runtime does not run on this aarch64 host (`The Robolectric native runtime is not supported
 * on Linux (aarch64)`), so the upstream file cannot be executed here — a limit of this machine, not of the code.
 *
 * ⇒ These two functions ([LoraKohya.renames], [LoraKohya.modulesFromTensors]) touch no JSON at all, so the
 * decisions they make — which kohya key names which module — are checked on every machine.
 */
class LoraKohyaPureTest {

    @Test
    fun theTestersKeyGetsTheEnginesName() {
        val modules = LoraKohya.modulesFromTensors(listOf("layers.0.proj.q.weight", "layers.0.proj.k.weight", "layers.0.mlp.fc1.bias"))
        val r = LoraKohya.renames(listOf("lora_unet_layers_0_proj_q.lora_down.weight", "lora_unet_layers_0_proj_q.alpha"), modules)
        assertEquals("diffusion_model.layers.0.proj.q.lora_down.weight", r["lora_unet_layers_0_proj_q.lora_down.weight"])
        assertEquals("diffusion_model.layers.0.proj.q.alpha", r["lora_unet_layers_0_proj_q.alpha"])
    }

    @Test
    fun anUnderscoreInsideAModuleNameStays() {
        // `proj_out` is one name: the model's own tensors say so.
        val modules = LoraKohya.modulesFromTensors(listOf("model.diffusion_model.layers.3.attn.proj_out.weight"))
        val r = LoraKohya.renames(listOf("lora_unet_layers_3_attn_proj_out.lora_up.weight"), modules)
        assertEquals("diffusion_model.layers.3.attn.proj_out.lora_up.weight", r.values.single())
    }

    @Test
    fun aFusedQkvStandsForItsThreeParts() {
        val modules = LoraKohya.modulesFromTensors(listOf("layers.1.proj.qkv.weight"))
        assertTrue("layers.1.proj.q" in modules && "layers.1.proj.k" in modules && "layers.1.proj.v" in modules)
        val r = LoraKohya.renames(listOf("lora_unet_layers_1_proj_v.lora_down.weight"), modules)
        assertEquals("diffusion_model.layers.1.proj.v.lora_down.weight", r.values.single())
    }

    @Test
    fun unknownAmbiguousAndTextEncoderKeysAreLeftAlone() {
        // `a.b_c` and `a_b.c` flatten alike: neither is guessed.
        val modules = setOf("a.b_c", "a_b.c", "layers.0.proj.q")
        val r = LoraKohya.renames(
            listOf("lora_unet_a_b_c.lora_down.weight", "lora_unet_nowhere_9.lora_down.weight", "lora_te1_text_model.lora_down.weight"),
            modules,
        )
        assertTrue(r.isEmpty())
    }
}
