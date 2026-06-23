package com.example.screensplit

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var cloneSurface: SurfaceView
    private lateinit var projectionManager: MediaProjectionManager
    private var surfaceReady = false
    private var pendingResultCode: Int? = null
    private var pendingResultData: Intent? = null

    companion object {
        const val REQUEST_CODE_CAPTURE = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webview)
        cloneSurface = findViewById(R.id.cloneSurface)

        webView.settings.javaScriptEnabled = true
        webView.loadUrl("https://www.google.com")

        projectionManager =
            getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        // Track surface lifecycle. We need BOTH the surface ready AND
        // permission granted before we can start drawing into it.
        cloneSurface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                // Register the live surface in a static holder the service can read.
                CloneSurfaceHolder.surface = holder.surface
                CloneSurfaceHolder.width = cloneSurface.width
                CloneSurfaceHolder.height = cloneSurface.height
                tryStartService()
            }

            override fun surfaceChanged(
                holder: SurfaceHolder, format: Int, width: Int, height: Int
            ) {
                CloneSurfaceHolder.width = width
                CloneSurfaceHolder.height = height
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
                CloneSurfaceHolder.surface = null
            }
        })

        // Request capture permission immediately; we don't need to wait for
        // the surface to ask for permission, only to start drawing.
        startActivityForResult(
            projectionManager.createScreenCaptureIntent(),
            REQUEST_CODE_CAPTURE
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_CAPTURE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                pendingResultCode = resultCode
                pendingResultData = data
                tryStartService()
            }
            // If the user denies the prompt, resultCode != RESULT_OK and we
            // simply don't start the service. The left-side WebView still
            // works normally either way.
        }
    }

    private fun tryStartService() {
        val code = pendingResultCode
        val data = pendingResultData
        if (surfaceReady && code != null && data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra("resultCode", code)
                putExtra("data", data)
                // Pass the source crop region (left half) so the service
                // knows which part of the screen to capture and avoid the
                // feedback loop of the clone capturing itself.
                putExtra("cropWidthPx", webView.width)
                putExtra("cropHeightPx", webView.height)
            }
            startForegroundService(serviceIntent)
        }
    }
}
