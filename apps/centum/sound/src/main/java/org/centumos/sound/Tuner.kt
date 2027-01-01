package org.centumos.sound

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.util.Log
import kotlin.math.log10

/** Gives a profile to the sound system. Session 0 is everything that the phone plays. */
class Tuner(private val session: Int, private val lost: () -> Unit = {}) {
    private var effect: DynamicsProcessing? = null
    private var shape: Boolean? = null

    fun apply(profile: Profile): Boolean = try {
        // The compressor is either part of the chain from the start or not at all.
        if (effect == null || shape != profile.night) open(profile.night)
        set(effect!!, profile)
        effect!!.enabled = true
        true
    } catch (e: RuntimeException) {
        // The effect library of the phone may be missing, or another app holds it.
        Log.w("CentumSound", "No sound effect for session $session", e)
        close()
        false
    }

    private fun open(night: Boolean) {
        close()
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, Curve.FINE, night, if (night) 1 else 0, false, 0, true,
        ).setPreferredFrameDuration(10f).build()
        effect = DynamicsProcessing(100, session, config).apply {
            setControlStatusListener { _, controls -> if (!controls) lost() }
        }
        shape = night
    }

    private fun set(effect: DynamicsProcessing, profile: Profile) {
        val whole = Curve.whole(profile)
        val eq = DynamicsProcessing.Eq(true, true, Curve.FINE)
        whole.forEachIndexed { i, gain -> eq.setBand(i, DynamicsProcessing.EqBand(true, Curve.edge(i), gain)) }
        effect.setPreEqAllChannelsTo(eq)
        val level = Curve.quieter(whole) + profile.boost
        effect.setInputGainbyChannel(0, level + side(-profile.balance))
        effect.setInputGainbyChannel(1, level + side(profile.balance))
        if (profile.night) {
            effect.setMbcBandAllChannelsTo(0, DynamicsProcessing.MbcBand(true, 20000f, 12f, 180f, 2.6f, -34f, 8f, -80f, 1f, 0f, 9f))
        }
        // Nothing gets louder than the phone can play without crackling.
        effect.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 20f, -0.8f, 0f))
    }

    fun close() {
        effect?.run {
            setControlStatusListener(null)
            runCatching { enabled = false }
            release()
        }
        effect = null
        shape = null
    }

    companion object {
        /** The side that the balance leaves gets quieter, the other one stays. */
        fun side(towards: Float): Float = if (towards >= 0) 0f else 20 * log10((1 + towards).coerceAtLeast(0.001f))

        fun possible(): Boolean = AudioEffect.queryEffects().orEmpty().any { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }
    }
}
