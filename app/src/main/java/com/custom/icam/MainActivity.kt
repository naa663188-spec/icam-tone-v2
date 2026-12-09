package com.custom.icam

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.hardware.camera2.CaptureRequest
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import jp.co.cyberagent.android.gpuimage.GPUImage
import jp.co.cyberagent.android.gpuimage.GPUImageView
import jp.co.cyberagent.android.gpuimage.util.Rotation
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var gpuImageView: GPUImageView
    private lateinit var imgThumb: ImageView
    private lateinit var liveFilter: IphoneToneFilter
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var isBackCamera = true
    private var flashEnabled = false
    private var currentStyle = 0
    private var lastPhotoUri: Uri? = null
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        gpuImageView = findViewById(R.id.gpuImageView)
        imgThumb = findViewById(R.id.imgThumb)
        liveFilter = IphoneToneFilter(currentStyle)
        gpuImageView.setScaleType(GPUImage.ScaleType.CENTER_CROP)
        gpuImageView.filter = liveFilter

        val btnFlash = findViewById<TextView>(R.id.btnFlash)
        val btnZoom1x = findViewById<TextView>(R.id.btnZoom1x)
        val btnZoom2x = findViewById<TextView>(R.id.btnZoom2x)
        val stylesBar = findViewById<View>(R.id.stylesBar)

        findViewById<TextView>(R.id.btnStylesToggle).setOnClickListener {
            stylesBar.visibility = if (stylesBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        btnFlash.setOnClickListener {
            flashEnabled = !flashEnabled
            btnFlash.setTextColor(if (flashEnabled) Color.parseColor("#FFD60A") else Color.parseColor("#88FFFFFF"))
            imageCapture?.flashMode = if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        }

        btnZoom1x.setOnClickListener {
            camera?.cameraControl?.setZoomRatio(1.0f)
            btnZoom1x.setBackgroundResource(R.drawable.ios26_active_tab)
            btnZoom1x.setTextColor(Color.parseColor("#FFD60A"))
            btnZoom2x.background = null
            btnZoom2x.setTextColor(Color.WHITE)
        }

        btnZoom2x.setOnClickListener {
            camera?.cameraControl?.setZoomRatio(2.0f)
            btnZoom2x.setBackgroundResource(R.drawable.ios26_active_tab)
            btnZoom2x.setTextColor(Color.parseColor("#FFD60A"))
            btnZoom1x.background = null
            btnZoom1x.setTextColor(Color.WHITE)
        }

        findViewById<View>(R.id.btnCapture).setOnClickListener { takeFullResPhoto() }
        findViewById<TextView>(R.id.btnSwitchCam).setOnClickListener {
            isBackCamera = !isBackCamera
            startCamera()
        }

        imgThumb.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, lastPhotoUri ?: MediaStore.Images.Media.EXTERNAL_CONTENT_URI))
        }

        setupStyleTabs()
        setupModeTabs()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            requestPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun setupStyleTabs() {
        val badge = findViewById<TextView>(R.id.btnStyleBadge)
        val styleItems = listOf(
            Triple(findViewById<TextView>(R.id.styleStandard), 0, "STANDARD"),
            Triple(findViewById<TextView>(R.id.styleRich), 1, "RICH CONTRAST"),
            Triple(findViewById<TextView>(R.id.styleVibrant), 2, "VIBRANT"),
            Triple(findViewById<TextView>(R.id.styleWarm), 3, "WARM"),
            Triple(findViewById<TextView>(R.id.styleCool), 4, "COOL")
        )
        styleItems.forEach { (view, index, label) ->
            view.setOnClickListener {
                currentStyle = index
                liveFilter.setStyle(index)
                badge.text = "SMART HDR 5  ·  $label"
                styleItems.forEach { (v, _, _) ->
                    v.background = null
                    v.setTextColor(Color.WHITE)
                }
                view.setBackgroundResource(R.drawable.ios26_active_tab)
                view.setTextColor(Color.parseColor("#FFD60A"))
            }
        }
    }

    private fun setupModeTabs() {
        val tabs = listOf<TextView>(
            findViewById(R.id.modeVideo),
            findViewById(R.id.modePhoto),
            findViewById(R.id.modePortrait)
        )
        tabs.forEach { tab ->
            tab.setOnClickListener {
                tabs.forEach {
                    it.background = null
                    it.setTextColor(Color.parseColor("#DDFFFFFF"))
                }
                tab.setBackgroundResource(R.drawable.ios26_active_tab)
                tab.setTextColor(Color.parseColor("#FFD60A"))
            }
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            gpuImageView.setRotation(if (isBackCamera) Rotation.ROTATION_90 else Rotation.ROTATION_270)

            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().apply {
                    setAnalyzer(cameraExecutor) { img ->
                        val b = img.toBitmap()
                        runOnUiThread { gpuImageView.setImage(b) }
                        img.close()
                    }
                }

            val capBuilder = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setFlashMode(if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)

            Camera2Interop.Extender(capBuilder).apply {
                setCaptureRequestOption(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, 0)
                setCaptureRequestOption(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
            }

            imageCapture = capBuilder.build()
            val selector = if (isBackCamera) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA

            provider.unbindAll()
            camera = provider.bindToLifecycle(this, selector, analysis, imageCapture)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takeFullResPhoto() {
        val capture = imageCapture ?: return
        capture.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val buf = image.planes[0].buffer
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                val fallbackRot = image.imageInfo.rotationDegrees
                image.close()

                val exif = ExifInterface(ByteArrayInputStream(bytes))
                val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                val exifRot = when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> fallbackRot
                }

                var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                val m = Matrix().apply {
                    if (exifRot != 0) postRotate(exifRot.toFloat())
                    if (!isBackCamera) postScale(-1f, 1f)
                }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)

                val gpu = GPUImage(this@MainActivity).apply {
                   setImage(bmp)
                   setFilter(IphoneToneFilter.createFullIphonePipeline(currentStyle))
                }
                
                val res = gpu.bitmapWithFilterApplied

                val vals = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/iCamTone")
                }
                contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, vals)?.let { uri ->
                    contentResolver.openOutputStream(uri)?.use { res.compress(Bitmap.CompressFormat.JPEG, 98, it) }
                    lastPhotoUri = uri
                    runOnUiThread {
                        imgThumb.setImageBitmap(res)
                        Toast.makeText(this@MainActivity, "Tersimpan", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            override fun onError(e: ImageCaptureException) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "Gagal: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }
}
