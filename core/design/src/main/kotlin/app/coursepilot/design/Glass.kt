package app.coursepilot.design

import top.yukonga.miuix.kmp.shader.isRenderEffectSupported
import top.yukonga.miuix.kmp.shader.isRuntimeShaderSupported

/**
 * Runtime capability gates for miuix-blur. All glass calls must check these.
 * API 33+: blur + highlight; API 32: backdrop sampling only; below: tinted fallback.
 */
object GlassCapability {
    val canBlur: Boolean get() = isRuntimeShaderSupported()
    val canSample: Boolean get() = isRenderEffectSupported()
}
