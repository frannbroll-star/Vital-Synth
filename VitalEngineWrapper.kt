package com.vitalsynth

import android.content.Context
import android.os.ParcelFileDescriptor
import java.io.File

class VitalEngineWrapper {
    companion object {
        init {
            System.loadLibrary("vitalsynth_jni")
        }
    }

    @Volatile
    private var nativeHandle: Long = 0L

    fun start(context: Context) {
        if (nativeHandle != 0L) return
        Thread(null, {
            try {
                val wtDir = File(context.filesDir, "Wavetables").apply { mkdirs() }
                val presetsDir = File(context.filesDir, "Presets").apply { mkdirs() }
                copyAssetsIfNeeded(context, "Wavetables", wtDir)

                val h = nativeCreate()
                nativeConfigureAssets(h, wtDir.absolutePath, presetsDir.absolutePath)
                nativeStart(h)
                nativeHandle = h
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }, "VitalAudioEngine", 8 * 1024 * 1024).start()
    }

    fun stop() {
        val h = nativeHandle
        nativeHandle = 0L
        if (h != 0L) {
            nativeStop(h)
            nativeDestroy(h)
        }
    }

    private fun copyAssetsIfNeeded(context: Context, assetDir: String, destDir: File) {
        val files = context.assets.list(assetDir) ?: return
        for (name in files) {
            val outFile = File(destDir, name)
            if (!outFile.exists()) {
                context.assets.open("$assetDir/$name").use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    fun noteOn(note: Int, velocity: Float = 0.85f) { if (nativeHandle != 0L) nativeNoteOn(nativeHandle, note, velocity) }
    fun noteOff(note: Int) { if (nativeHandle != 0L) nativeNoteOff(nativeHandle, note) }
    fun allNotesOff() { if (nativeHandle != 0L) nativeAllNotesOff(nativeHandle) }
    fun setPitchWheel(value: Float) { if (nativeHandle != 0L) nativeSetPitchWheel(nativeHandle, value) }
    fun setModWheel(value: Float) { if (nativeHandle != 0L) nativeSetModWheel(nativeHandle, value) }

    fun setParameter(name: String, value: Float) { if (nativeHandle != 0L) nativeSetParameter(nativeHandle, name, value) }
    fun getParameter(name: String): Float = if (nativeHandle != 0L) nativeGetParameter(nativeHandle, name) else 0f
    fun loadWavetable(oscIndex: Int, name: String): Boolean = if (nativeHandle != 0L) nativeLoadWavetable(nativeHandle, oscIndex, name) else false
    fun loadFactoryPreset(index: Int): Boolean = if (nativeHandle != 0L) nativeLoadFactoryPreset(nativeHandle, index) else false

    fun connectModulation(source: String, dest: String, amount: Float): Boolean =
        if (nativeHandle != 0L) nativeConnectModulation(nativeHandle, source, dest, amount) else false
    fun setModulationAmount(source: String, dest: String, amount: Float) {
        if (nativeHandle != 0L) nativeSetModulationAmount(nativeHandle, source, dest, amount)
    }
    fun disconnectModulation(source: String, dest: String) {
        if (nativeHandle != 0L) nativeDisconnectModulation(nativeHandle, source, dest)
    }
    fun listModulationsJSON(): String =
        if (nativeHandle != 0L) nativeListModulationsJSON(nativeHandle) else "[]"

    fun startRecording(pfd: ParcelFileDescriptor): Boolean =
        if (nativeHandle != 0L) nativeStartRecording(nativeHandle, pfd.detachFd()) else false
    fun stopRecording(): Long =
        if (nativeHandle != 0L) nativeStopRecording(nativeHandle) else 0L

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeStart(handle: Long): Boolean
    private external fun nativeStop(handle: Long)
    private external fun nativeConfigureAssets(handle: Long, wtDir: String, presetsDir: String)
    private external fun nativeNoteOn(handle: Long, note: Int, velocity: Float)
    private external fun nativeNoteOff(handle: Long, note: Int)
    private external fun nativeAllNotesOff(handle: Long)
    private external fun nativeSetPitchWheel(handle: Long, value: Float)
    private external fun nativeSetModWheel(handle: Long, value: Float)
    private external fun nativeSetParameter(handle: Long, name: String, value: Float)
    private external fun nativeGetParameter(handle: Long, name: String): Float
    private external fun nativeLoadWavetable(handle: Long, oscIndex: Int, name: String): Boolean
    private external fun nativeLoadFactoryPreset(handle: Long, index: Int): Boolean
    private external fun nativeConnectModulation(handle: Long, source: String, dest: String, amount: Float): Boolean
    private external fun nativeSetModulationAmount(handle: Long, source: String, dest: String, amount: Float)
    private external fun nativeDisconnectModulation(handle: Long, source: String, dest: String)
    private external fun nativeListModulationsJSON(handle: Long): String
    private external fun nativeStartRecording(handle: Long, fd: Int): Boolean
    private external fun nativeStopRecording(handle: Long): Long
}
