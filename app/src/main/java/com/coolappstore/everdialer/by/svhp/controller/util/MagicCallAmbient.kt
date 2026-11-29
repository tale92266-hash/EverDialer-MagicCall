/*
 * Ever Dialer - Magic Call (Outgoing).
 *
 * Copyright (C) 2026 Hari Prabhu and Ever Dialer contributors
 * (https://github.com/hari161008/Ever-Dialer)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Ambient background sound for a Magic Call, synthesised with AudioTrack
 * (no audio files, no microphone, no recording). Three presets, kept
 * deliberately quiet so the "other side" sounds like a real place.
 * "Off" plays nothing. Voice recording of a caller voice is NOT part of
 * this build (deferred on purpose — see the change report).
 */

package com.coolappstore.everdialer.by.svhp.controller.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

object MagicCallAmbient {

    private const val SAMPLE_RATE = 22050
    private const val LOOP_SECONDS = 4

    private var track: AudioTrack? = null
    private var currentPreset: String? = null

    /** Starts the ambient loop for [preset] ("traffic" / "airport" / "office" / "off"). */
    fun start(preset: String) {
        stop()
        if (preset == MagicCallAmbientPreset.OFF) return
        try {
            val pcm = synthesize(preset)
            if (pcm.isEmpty()) return
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val bytes = pcm.size * 2
            val t = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(pcm, 0, pcm.size)
            t.setLoopPoints(0, pcm.size, -1)
            t.setVolume(0.35f)
            t.play()
            track = t
            currentPreset = preset
        } catch (_: Exception) {
            stop()
        }
    }

    fun stop() {
        try {
            track?.stop()
        } catch (_: Exception) {
        }
        try {
            track?.release()
        } catch (_: Exception) {
        }
        track = null
        currentPreset = null
    }

    fun isPlaying(): Boolean = track != null

    /**
     * Generates one 4-second mono 16-bit loop.
     * Traffic: low brown-noise rumble with slow swells (passing cars).
     * Airport: brighter band-limited noise with a slow murmur wobble.
     * Office: very quiet low noise with faint soft ticks (keyboard-like).
     */
    private fun synthesize(preset: String): ShortArray {
        val n = SAMPLE_RATE * LOOP_SECONDS
        val out = ShortArray(n)
        val rnd = Random(0x5EED1234)
        var brown = 0.0
        var last = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SAMPLE_RATE
            val white = rnd.nextDouble() * 2.0 - 1.0
            brown = (brown + 0.02 * white) / 1.02
            // One-pole low-pass for the "murmur" layer.
            last += 0.08 * (white - last)
            val swell = 0.6 + 0.4 * sin(2.0 * PI * 0.25 * t) // slow 4s swell
            val sample = when (preset) {
                MagicCallAmbientPreset.AIRPORT -> {
                    // Brighter crowd murmur: low-passed noise + slow wobble.
                    (last * 0.55 + 0.18 * sin(2.0 * PI * 3.0 * t) * last) * swell
                }
                MagicCallAmbientPreset.OFFICE -> {
                    // Very quiet room tone + a soft tick roughly every 0.7s.
                    val tick = if (i % (SAMPLE_RATE * 7 / 10) < 220) 0.25 * sin(2.0 * PI * 1400.0 * (i % 220) / SAMPLE_RATE) else 0.0
                    brown * 0.35 + tick * 0.12
                }
                else -> { // TRAFFIC
                    brown * 1.6 * swell + last * 0.25
                }
            }
            val clamped = sample.coerceIn(-1.0, 1.0)
            out[i] = (clamped * Short.MAX_VALUE * 0.5).toInt().toShort()
        }
        // Crossfade the loop ends so the repeat has no click.
        val fade = SAMPLE_RATE / 20
        for (i in 0 until fade) {
            val f = i.toDouble() / fade
            out[i] = (out[i] * f).toInt().toShort()
            val j = n - 1 - i
            out[j] = (out[j] * f).toInt().toShort()
        }
        return out
    }
}
