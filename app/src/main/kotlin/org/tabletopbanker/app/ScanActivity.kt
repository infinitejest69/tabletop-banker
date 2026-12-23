package org.tabletopbanker.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory

/** Shows the camera until it sees a QR code, then hands back its text. */
class ScanActivity : Activity() {
    private lateinit var camera: DecoratedBarcodeView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        camera = DecoratedBarcodeView(this).apply {
            fitsSystemWindows = true
            setStatusText(getString(R.string.scan_help))
            statusView.apply {
                val space = (HELP_SPACE_DP * resources.displayMetrics.density).toInt()
                setPadding(space, space, space, space)
                gravity = Gravity.CENTER
                textSize = 17f
                // White alone is hard to read over a bright picture.
                setTextColor(Color.WHITE)
                setBackgroundColor(getColor(R.color.ink))
            }
            barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            decodeSingle {
                setResult(RESULT_OK, Intent().putExtra(TEXT, it.text))
                finish()
            }
        }
        setContentView(camera)
        if (savedInstanceState == null && !allowed()) requestPermissions(arrayOf(Manifest.permission.CAMERA), 0)
    }

    override fun onResume() {
        super.onResume()
        if (allowed()) camera.resume()
    }

    override fun onPause() {
        camera.pause()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        // Android sends no answer at all when the question was interrupted.
        if (allowed()) return
        AlertDialog.Builder(this)
            .setTitle(R.string.camera_title)
            .setMessage(R.string.camera_help)
            .setPositiveButton(R.string.done, null)
            .setOnDismissListener { finish() }
            .show()
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val TEXT = "text"
        private const val HELP_SPACE_DP = 16
    }
}
