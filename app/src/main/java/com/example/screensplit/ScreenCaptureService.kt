package com.example.screensplit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import androidx.core.app.NotificationCompat

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth = 0
    private var screenHeight = 0
    private var cropWidthPx = 0
    private var cropHeightPx = 0

    companion object {
        const val CHANNEL_ID = "screen_capture_channel"
        const val NOTIFICATION_ID = 1
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())

        if (intent == null) return START_NOT_STICKY

        val resultCode = intent.getIntExtra("resultCode", -1)
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra("data", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra("data")
        }
        cropWidthPx = intent.getIntExtra("cropWidthPx", 0)
        cropHeightPx = intent.getIntExtra("cropHeightPx", 0)

        if (data == null || resultCode == -1) {
            stopSelf()
            return START_NOT_STICKY
        }

        val projectionManager =
            getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = projectionManager.getMediaProjection(resultCode, data)

        startCapture()
        return START_STICKY
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager().defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        val density = metrics.densityDpi

        if (cropWidthPx <= 0) cropWidthPx = screenWidth / 2
        if (cropHeightPx <= 0) cropHeightPx = screenHeight

        // We capture the FULL screen into the ImageReader (capture APIs
        // require matching the virtual display to real screen size),
        // then crop to just the left half (cropWidthPx) in software
        // before drawing — this avoids the clone capturing itself.
        imageReader = ImageReader.newInstance(
            screenWidth, screenHeight, android.graphics.PixelFormat.RGBA_8888, 2
        )

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ScreenSplitCapture",
            screenWidth, screenHeight, density,
            android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                drawFrame(image)
            } finally {
                image.close()
            }
        }, null)
    }

    private fun drawFrame(image: android.media.Image) {
        val targetSurface = CloneSurfaceHolder.surface ?: return
        if (!targetSurface.isValid) return

        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * screenWidth

        val fullBitmap = Bitmap.createBitmap(
            screenWidth + rowPadding / pixelStride,
            screenHeight,
            Bitmap.Config.ARGB_8888
        )
        fullBitmap.copyPixelsFromBuffer(buffer)

        // Crop to left half only (the side that's NOT the clone surface)
        val safeCropWidth = cropWidthPx.coerceAtMost(fullBitmap.width)
        val safeCropHeight = cropHeightPx.coerceAtMost(fullBitmap.height)
        val croppedBitmap = Bitmap.createBitmap(
            fullBitmap, 0, 0, safeCropWidth, safeCropHeight
        )

        val canvas = targetSurface.lockCanvas(null) ?: run {
            fullBitmap.recycle()
            croppedBitmap.recycle()
            return
        }
        try {
            val destRect = Rect(0, 0, canvas.width, canvas.height)
            canvas.drawBitmap(croppedBitmap, null, destRect, null)
        } finally {
            targetSurface.unlockCanvasAndPost(canvas)
            fullBitmap.recycle()
            croppedBitmap.recycle()
        }
    }

    private fun windowManager() =
        getSystemService(WINDOW_SERVICE) as android.view.WindowManager

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Screen Capture", NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Screen clone running")
            .setContentText("Mirroring left half of screen")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
