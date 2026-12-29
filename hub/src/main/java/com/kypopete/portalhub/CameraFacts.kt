package com.kypopete.portalhub

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

/** What the camera offers to ordinary apps, which can be less than the sensor is capable of. */
object CameraFacts {
    class Size(val width: Int, val height: Int, val fps: Int)

    /** Reads the lists only: the camera isn't opened, so no permission is needed. */
    fun read(context: Context): String = runCatching {
        val manager = context.getSystemService(CameraManager::class.java)
        val cameras = manager.cameraIdList
        if (cameras.isEmpty()) return "Not found"
        cameras.joinToString("\n") { id ->
            val sizes = manager.getCameraCharacteristics(id)[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]
                ?: return@joinToString "Camera $id gives no sizes"
            val video = sizes.getOutputSizes(SurfaceTexture::class.java).orEmpty().map {
                val nanos = runCatching { sizes.getOutputMinFrameDuration(SurfaceTexture::class.java, it) }.getOrDefault(0)
                Size(it.width, it.height, if (nanos > 0) Math.round(1e9 / nanos).toInt() else 0)
            }
            val photo = sizes.getOutputSizes(ImageFormat.JPEG).orEmpty().map { Size(it.width, it.height, 0) }
            (if (cameras.size > 1) "Camera $id: " else "") + describe(video, photo)
        }
    }.getOrElse { "Couldn’t be read: ${it.message}" }

    fun describe(video: List<Size>, photo: List<Size>): String {
        val largest = video.maxByOrNull { it.width * it.height } ?: return "No video sizes"
        fun Size.words() = "$width × $height" + if (fps > 0) " at $fps fps" else ""
        fun has(width: Int, height: Int) = video.firstOrNull { it.width == width && it.height == height }
        val lines = mutableListOf("Largest video ${largest.words()}")
        lines += listOf("1080p" to has(1920, 1080), "720p" to has(1280, 720)).joinToString("  ·  ") { (name, size) ->
            if (size == null) "$name no" else "$name yes" + if (size.fps > 0) ", ${size.fps} fps" else ""
        }
        photo.maxByOrNull { it.width * it.height }?.let { lines += "Largest photo ${it.words()}" }
        return lines.joinToString("\n")
    }
}
