package fr.aleph00.amidiag

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import kotlin.concurrent.thread

/** Only a preview in RAM. Stop the camera when the dialog or its activity leaves the screen. */
internal class CameraDialog(private val host: Activity, private val scanned: (String) -> Unit) :
    TextureView.SurfaceTextureListener {
    private val preview = TextureView(host)
    private val dialog = AlertDialog.Builder(host).setTitle("Cadrer le QR de l’empreinte")
        .setView(preview).setNegativeButton("Annuler", null).create()
    private val main = Handler(Looper.getMainLooper())
    private var device: CameraDevice? = null
    private var output: Surface? = null
    private var closed = false

    fun show() {
        dialog.setOnDismissListener { close() }
        preview.surfaceTextureListener = this
        dialog.show()
        preview.layoutParams = preview.layoutParams.apply { height = host.dp(360) }
    }

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        device?.close()
        output?.release()
        dialog.dismiss()
    }

    private fun failed() {
        if (closed) return
        close()
        Toast.makeText(host, "Caméra indisponible · coller l’empreinte", Toast.LENGTH_LONG).show()
    }

    private fun sample() {
        if (closed) return
        val bitmap = preview.getBitmap(720, 960) ?: return failed()
        thread(name = "ami-qr") {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val text = readQr(pixels, bitmap.width, bitmap.height)
            bitmap.recycle()
            main.post {
                if (!closed) {
                    if (text == null) main.postDelayed(::sample, 300)
                    else { close(); scanned(text) }
                }
            }
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (host.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return failed()
        try {
            val manager = host.getSystemService(CameraManager::class.java)
            val id = manager.cameraIdList.first {
                manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
            }
            val sizes = manager.getCameraCharacteristics(id)[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]!!
                .getOutputSizes(SurfaceTexture::class.java)
            val size = sizes.minBy { kotlin.math.abs(it.width - 960) + kotlin.math.abs(it.height - 720) }
            texture.setDefaultBufferSize(size.width, size.height)
            val target = Surface(texture)
            output = target
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); failed() }
                override fun onDisconnected(camera: CameraDevice) { camera.close(); failed() }
                @Suppress("DEPRECATION")
                override fun onOpened(camera: CameraDevice) {
                    if (closed) return camera.close()
                    device = camera
                    try {
                        camera.createCaptureSession(listOf(target), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigureFailed(session: CameraCaptureSession) = failed()
                            override fun onConfigured(session: CameraCaptureSession) {
                                if (closed) return
                                try {
                                    val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                    request.addTarget(target)
                                    session.setRepeatingRequest(request.build(), null, main)
                                    main.postDelayed(::sample, 400)
                                } catch (_: Exception) { failed() }
                            }
                        }, main)
                    } catch (_: Exception) { failed() }
                }
            }, main)
        } catch (_: Exception) { failed() }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { close(); return true }
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
}
