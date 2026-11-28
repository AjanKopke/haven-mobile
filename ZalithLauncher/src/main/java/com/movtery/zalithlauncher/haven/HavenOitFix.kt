/*
 * Haven Mobile, based on Zalith Launcher 2
 * Copyright (C) 2026 Haven Client
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.movtery.zalithlauncher.haven

import com.movtery.zalithlauncher.game.version.installed.utils.isBiggerOrEqualVer
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Minecraft 26.3 crashed on Mali phones (Samsung A-series, Infinix...) with "Failed to load required shader programs:
 * oit_transmittance_*": its new transparency shader writes its outputs with a loop index, which desktop GLSL allows
 * and GLSL ES does not. A small resource pack replaces that one include with constant indices; it is turned on in
 * options.txt for 26.3 only (the pack says format 97, so a newer game drops it by itself).
 */
object HavenOitFix {
    private const val PACK = "haven-mobile-26.3.zip"
    private const val ENTRY = "file/$PACK"

    /** resourcePacks for options.txt with the fix on (26.3) or off (others), or null when nothing changes */
    fun packs(gameDir: File, mc: String, current: List<String>): List<String>? {
        val on = mc.isBiggerOrEqualVer("26.3")
        if (on) runCatching { write(File(gameDir, "resourcepacks/$PACK")) }.onFailure { return null }
        val list = current.ifEmpty { listOf("vanilla") }
        return when {
            on && ENTRY !in list -> list + ENTRY
            !on && ENTRY in list -> list - ENTRY
            else -> null
        }
    }

    private fun write(file: File) {
        val bytes = mapOf(
            "pack.mcmeta" to """{"pack":{"description":"Haven Mobile: 26.3 telefon uyumu","min_format":97,"max_format":97}}""",
            "assets/minecraft/shaders/include/oit_add_transmittance.glsl" to SHADER,
        )
        if (file.isFile && file.length() > 0 && file.lastModified() >= BUILT) return
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        ZipOutputStream(tmp.outputStream()).use { zip ->
            bytes.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
        file.delete()
        if (!tmp.renameTo(file)) error("could not write $file")
    }

    /** files older than this were written by an earlier fix and are rewritten */
    private const val BUILT = 1795900000000L

    private val SHADER = """#ifndef MINECRAFT_OIT_ADD_TRANSMITTANCE_GLSL
#define MINECRAFT_OIT_ADD_TRANSMITTANCE_GLSL

layout(location = 0) out vec4 coeff[OIT_COEFF_ATTACHMENT_COUNT];

void addTransmittance(float transmittance) {
    float coefficients[OIT_COEFF_COUNT];
    for (int i = 0; i < OIT_COEFF_COUNT; i++) {
        coefficients[i] = 0.0;
    }

    float absorbance = toAbsorbance(transmittance);

    float originalDepth = normalizeDepth(gl_FragCoord.z);
    float depth = originalDepth * float(OIT_NUMBER_OF_DEPTH_BINS - 1) / float(OIT_NUMBER_OF_DEPTH_BINS);

    float averageAbsorbance = absorbance * (1.0 - depth);
    coefficients[0] = averageAbsorbance;

    int depthBinIndex = int(floor(originalDepth * float(OIT_NUMBER_OF_DEPTH_BINS - 1)));
    // The tree starts at the coefficient 1
    int treeIndex = depthBinIndex + OIT_COEFF_COUNT;

    for (int waveletLevel = 0; waveletLevel <= OIT_WAVELET_RANK; waveletLevel++) {
        int power = OIT_WAVELET_RANK - waveletLevel;
        int parentIndex = treeIndex >> 1;
        float indexAtParentLevel = float(parentIndex & ((1 << power) - 1));

        int isRightHalf = treeIndex & 1;
        int waveletSign = 1 - (isRightHalf << 1);
        float waveletWidth = exp2(float(-power));
        float waveletHeightScale = exp2(float(power) * 0.5);
        float depthOffsetRelativeToWavelet = depth - waveletWidth * indexAtParentLevel;
        float distanceFromWaveletEdge = float(isRightHalf) * waveletWidth + float(waveletSign) * depthOffsetRelativeToWavelet;
        float differenceCoefficient = distanceFromWaveletEdge * waveletHeightScale * absorbance;
        coefficients[parentIndex] = differenceCoefficient;

        treeIndex = parentIndex;
    }

    // Haven Mobile: GLSL ES only allows constant indices on fragment output arrays
    coeff[0] = vec4(coefficients[0], coefficients[1], coefficients[2], coefficients[3]);
    #if OIT_COEFF_ATTACHMENT_COUNT > 1
    coeff[1] = vec4(coefficients[4], coefficients[5], coefficients[6], coefficients[7]);
    #endif
    #if OIT_COEFF_ATTACHMENT_COUNT > 2
    coeff[2] = vec4(coefficients[8], coefficients[9], coefficients[10], coefficients[11]);
    coeff[3] = vec4(coefficients[12], coefficients[13], coefficients[14], coefficients[15]);
    #endif
    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE
    gl_FragDepth = gl_FragCoord.z;
    #endif
}

#endif
"""
}
