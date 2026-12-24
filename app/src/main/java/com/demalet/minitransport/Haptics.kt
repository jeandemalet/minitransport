package com.demalet.minitransport

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.view.HapticFeedbackConstants

/**
 * Vibrations du jeu, demandees au vibreur lui-meme. performHapticFeedback suit le reglage « retour tactile »
 * du telephone, souvent coupe sur les Galaxy : le jeu restait muet sous le doigt. Ici, seul le reglage du jeu compte
 * (et celui des vibrations multimedia d'Android).
 */
class Haptics(context: Context, private val store: Store) {
    private val motor = context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
    private var last = 0L; private var force = 0
    private val tick = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    private val click = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
    private val heavy = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    private val twice = VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
    /** Ville perdue : trois coups qui s'alourdissent. */
    private val fall = VibrationEffect.createWaveform(longArrayOf(0, 60, 110, 80, 130, 220), intArrayOf(0, 110, 0, 170, 0, 255), -1)

    /** k : une constante de HapticFeedbackConstants, ou FALL. */
    fun play(k: Int) {
        val m = motor ?: return; if (!store.haptics) return
        val (e, f) = when (k) { FALL -> fall to 4; HapticFeedbackConstants.REJECT -> twice to 3; HapticFeedbackConstants.LONG_PRESS -> heavy to 3; HapticFeedbackConstants.CONFIRM -> click to 2; else -> tick to 1 }
        // Un geste declenche parfois deux signaux a la fois : le plus fort reste seul.
        val now = SystemClock.uptimeMillis(); if (now - last < 45 && f <= force) return
        last = now; force = f
        try {
            if (Build.VERSION.SDK_INT >= 33) m.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
            else @Suppress("DEPRECATION") m.vibrate(e, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        } catch (x: Exception) { android.util.Log.w("MiniVib", "vibration", x) }
    }
    companion object { const val FALL = -7 }
}
