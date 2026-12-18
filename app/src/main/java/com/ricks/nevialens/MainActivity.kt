package com.ricks.nevialens

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * NEVIALENS v1.0.1 — kamera Android an kreyòl.
 *
 * Sa app la fè san entènèt: foto, videyo, zoom, mòd pòtre (moun nan klè,
 * fon an flou ak reglaj entansite), netwaye foto. Entènèt sèvi sèlman
 * pou bouton Mizajou a nan Paramèt.
 *
 * Limit onèt: rezolisyon maksimòm (4K, megapiksèl) ak zoom optik depann
 * de kamera telefòn nan. App la mande pi gwo kalite telefòn nan bay epi
 * li montre rezolisyon reyèl foto a apre chak kaptir.
 */
class MainActivity : ComponentActivity() {

    private enum class Mode { PHOTO, VIDEO, PORTRAIT }

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private lateinit var previewView: PreviewView
    private lateinit var infoText: TextView
    private lateinit var captureButton: Button
    private lateinit var zoomLabel: TextView
    private lateinit var zoomSlider: SeekBar
    private lateinit var blurRow: LinearLayout
    private lateinit var blurLabel: TextView
    private lateinit var blurSlider: SeekBar
    private lateinit var modeButtons: Map<Mode, Button>

    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var mode = Mode.PHOTO
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var flashOn = false
    private var resolutionIndex = 0 // 0=Maksimòm, 1=4K, 2=1080p, 3=720p
    private var cleanPhoto = true
    private var blurIntensity = 70 // 0..100
    private var currentZoom = 1f
    private var maxZoom = 1f
    private var bindingReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        if (hasCameraPermission()) {
            bindCamera()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
                REQUEST_PERMISSIONS
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) {
            if (hasCameraPermission()) {
                bindCamera()
            } else {
                toast("NEVIALENS bezwen aksè kamera a pou l mache.")
                infoText.text = "Bay aksè kamera a nan Paramèt telefòn nan, apre relouvri app la."
            }
        }
    }

    override fun onDestroy() {
        recording?.stop()
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    // ------------------------------------------------------------ UI

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun darkButton(text: String): Button = Button(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.argb(140, 20, 20, 30))
        textSize = 13f
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        root.addView(
            previewView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Zoom ak dwèt (pinch) sou preview a.
        val pinch = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    setZoom(currentZoom * detector.scaleFactor)
                    return true
                }
            }
        )
        previewView.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            true
        }

        // Ba anlè: non app la, rezolisyon, flash, chanje kamera, paramèt.
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(120, 0, 0, 0))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        topBar.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo)
            contentDescription = "Logo NEVIALENS"
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        topBar.addView(TextView(this).apply {
            text = "NEVIALENS"
            setTextColor(Color.WHITE)
            textSize = 17f
            setPadding(0, 0, dp(8), 0)
        })
        val resolutionSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Maksimòm", "4K", "1080p", "720p")
            )
            setBackgroundColor(Color.argb(140, 20, 20, 30))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?, view: View?, position: Int, id: Long
                ) {
                    if (position != resolutionIndex) {
                        resolutionIndex = position
                        if (bindingReady && recording == null) bindCamera()
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        topBar.addView(resolutionSpinner)
        topBar.addView(darkButton("⚡ Flash").apply {
            setOnClickListener {
                flashOn = !flashOn
                applyFlash()
                toast(if (flashOn) "Flash aktive" else "Flash dezaktive")
            }
        })
        topBar.addView(darkButton("🔄 Kamera").apply {
            setOnClickListener {
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
                if (recording == null) bindCamera()
            }
        })
        topBar.addView(darkButton("⚙ Paramèt").apply {
            setOnClickListener { showSettings() }
        })
        root.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        // Ba anba: mòd yo, zoom, flou (pòtre), bouton kaptir, enfòmasyon.
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(120, 0, 0, 0))
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val photoBtn = darkButton("📷 Foto")
        val videoBtn = darkButton("🎬 Videyo")
        val portraitBtn = darkButton("🧑 Pòtre")
        modeButtons = mapOf(
            Mode.PHOTO to photoBtn,
            Mode.VIDEO to videoBtn,
            Mode.PORTRAIT to portraitBtn
        )
        photoBtn.setOnClickListener { setMode(Mode.PHOTO) }
        videoBtn.setOnClickListener { setMode(Mode.VIDEO) }
        portraitBtn.setOnClickListener { setMode(Mode.PORTRAIT) }
        modeRow.addView(photoBtn)
        modeRow.addView(videoBtn)
        modeRow.addView(portraitBtn)
        bottom.addView(modeRow)

        val zoomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        zoomLabel = TextView(this).apply {
            text = "Zoom 1.0×"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        zoomSlider = SeekBar(this).apply {
            max = 1000
            progress = 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val ratio = 1f + (maxZoom - 1f) * (progress / 1000f)
                        setZoom(ratio, fromSlider = true)
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        zoomRow.addView(zoomLabel)
        zoomRow.addView(
            zoomSlider,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        bottom.addView(zoomRow)

        blurRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        blurLabel = TextView(this).apply {
            text = "Flou fon an: $blurIntensity%"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        blurSlider = SeekBar(this).apply {
            max = 100
            progress = blurIntensity
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    blurIntensity = progress
                    blurLabel.text = "Flou fon an: $blurIntensity%"
                }

                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        blurRow.addView(blurLabel)
        blurRow.addView(
            blurSlider,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        bottom.addView(blurRow)

        captureButton = Button(this).apply {
            text = "● Pran foto"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(124, 58, 237))
            setOnClickListener { onCaptureClicked() }
        }
        bottom.addView(
            captureButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(58)
            ).apply { topMargin = dp(6) }
        )

        infoText = TextView(this).apply {
            text = "Ap louvri kamera a…"
            setTextColor(Color.argb(220, 255, 255, 255))
            textSize = 12f
            gravity = Gravity.CENTER
        }
        bottom.addView(infoText)

        root.addView(
            bottom,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        setContentView(root)
        refreshModeUi()
    }

    private fun setMode(newMode: Mode) {
        if (recording != null) {
            toast("Kanpe videyo a anvan w chanje mòd.")
            return
        }
        if (mode == newMode) return
        mode = newMode
        refreshModeUi()
        bindCamera()
    }

    private fun refreshModeUi() {
        modeButtons.forEach { (m, btn) ->
            btn.setBackgroundColor(
                if (m == mode) Color.rgb(124, 58, 237) else Color.argb(140, 20, 20, 30)
            )
        }
        blurRow.visibility = if (mode == Mode.PORTRAIT) View.VISIBLE else View.GONE
        captureButton.text = when (mode) {
            Mode.PHOTO -> "● Pran foto"
            Mode.PORTRAIT -> "● Pran pòtre"
            Mode.VIDEO -> if (recording != null) "■ Kanpe videyo a" else "● Kòmanse videyo"
        }
    }

    private fun toast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------------ Kamera

    private fun targetSize(): Size? = when (resolutionIndex) {
        1 -> Size(3840, 2160) // 4K si kamera a sipòte l
        2 -> Size(1920, 1080)
        3 -> Size(1280, 720)
        else -> null // Maksimòm: pi gwo kamera a bay
    }

    private fun resolutionLabel(): String = when (resolutionIndex) {
        1 -> "4K (si telefòn nan sipòte l)"
        2 -> "1080p"
        3 -> "720p"
        else -> "Maksimòm kamera a"
    }

    private fun bindCamera() {
        if (!hasCameraPermission()) return
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()
                provider.unbindAll()
                camera = if (mode == Mode.VIDEO) {
                    val quality = when (resolutionIndex) {
                        1 -> Quality.UHD
                        2 -> Quality.FHD
                        3 -> Quality.HD
                        else -> Quality.HIGHEST
                    }
                    val recorder = Recorder.Builder()
                        .setQualitySelector(
                            QualitySelector.from(
                                quality,
                                FallbackStrategy.higherQualityOrLowerThan(quality)
                            )
                        )
                        .build()
                    videoCapture = VideoCapture.withOutput(recorder)
                    imageCapture = null
                    provider.bindToLifecycle(this, selector, preview, videoCapture)
                } else {
                    val builder = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    targetSize()?.let { builder.setTargetResolution(it) }
                    imageCapture = builder.build()
                    videoCapture = null
                    provider.bindToLifecycle(this, selector, preview, imageCapture)
                }
                bindingReady = true
                val zoomState = camera?.cameraInfo?.zoomState?.value
                maxZoom = max(1f, zoomState?.maxZoomRatio ?: 1f)
                currentZoom = zoomState?.zoomRatio ?: 1f
                syncZoomUi()
                applyFlash()
                infoText.text =
                    "Rezolisyon: ${resolutionLabel()} • Zoom maksimòm: " +
                        String.format(Locale.US, "%.1f×", maxZoom) +
                        " (selon kamera telefòn nan)"
            } catch (e: Exception) {
                infoText.text = "Kamera a pa ka louvri: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun applyFlash() {
        imageCapture?.flashMode =
            if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        if (mode == Mode.VIDEO) {
            camera?.cameraControl?.enableTorch(flashOn)
        }
    }

    private fun setZoom(ratio: Float, fromSlider: Boolean = false) {
        val clamped = ratio.coerceIn(1f, max(1f, maxZoom))
        currentZoom = clamped
        camera?.cameraControl?.setZoomRatio(clamped)
        syncZoomUi(fromSlider)
    }

    private fun syncZoomUi(fromSlider: Boolean = false) {
        zoomLabel.text = String.format(Locale.US, "Zoom %.1f×", currentZoom)
        if (!fromSlider && maxZoom > 1f) {
            zoomSlider.progress = (((currentZoom - 1f) / (maxZoom - 1f)) * 1000).roundToInt()
        }
    }

    private fun onCaptureClicked() {
        when (mode) {
            Mode.PHOTO, Mode.PORTRAIT -> takePhoto()
            Mode.VIDEO -> if (recording != null) stopVideo() else startVideo()
        }
    }

    // ------------------------------------------------------------ Foto

    private fun takePhoto() {
        val capture = imageCapture ?: run {
            toast("Kamera a poko pare.")
            return
        }
        captureButton.isEnabled = false
        val tempFile = File(cacheDir, "nevialens_temp_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    ioExecutor.execute {
                        try {
                            var bitmap = loadBitmapUpright(tempFile)
                            if (mode == Mode.PORTRAIT) {
                                bitmap = applyPortraitBlur(bitmap, blurIntensity)
                            }
                            if (cleanPhoto) {
                                bitmap = cleanEnhance(bitmap)
                            }
                            val saved = savePhotoToGallery(bitmap)
                            runOnUiThread {
                                captureButton.isEnabled = true
                                if (saved != null) {
                                    val mp = bitmap.width.toLong() * bitmap.height / 1_000_000.0
                                    toast(
                                        "Foto sove nan galri a: ${bitmap.width}×${bitmap.height} " +
                                            String.format(Locale.US, "(%.1f MP)", mp)
                                    )
                                } else {
                                    toast("Foto a pa t ka sove.")
                                }
                            }
                        } catch (e: Exception) {
                            runOnUiThread {
                                captureButton.isEnabled = true
                                toast("Erè pandan tretman foto a: ${e.message}")
                            }
                        } finally {
                            tempFile.delete()
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    captureButton.isEnabled = true
                    toast("Foto a echwe: ${exception.message}")
                }
            }
        )
    }

    private fun loadBitmapUpright(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        // Kenbe jiska ~4K pou memwa a pa eksploze sou ti telefòn.
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 3840) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw IllegalStateException("Imaj la pa ka li")
        val orientation = ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }
        if (!matrix.isIdentity) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        return bitmap
    }

    private fun savePhotoToGallery(bitmap: Bitmap): Uri? {
        val name = "NEVIALENS_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/NEVIALENS"
                )
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        } ?: return null
        return uri
    }

    // ------------------------------------------------------------ Videyo

    private fun startVideo() {
        val capture = videoCapture ?: run {
            toast("Kamera a poko pare.")
            return
        }
        val name = "NEVIALENS_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/NEVIALENS"
                )
            }
        }
        val options = MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()
        var pending = capture.output.prepareRecording(this, options)
        if (hasAudioPermission()) {
            pending = pending.withAudioEnabled()
        }
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                recording = null
                refreshModeUi()
                if (event.hasError()) {
                    toast("Videyo a echwe: ${event.error}")
                } else {
                    toast("Videyo sove nan galri a.")
                }
            }
        }
        refreshModeUi()
        toast("Videyo ap anrejistre…")
    }

    private fun stopVideo() {
        recording?.stop()
    }

    // ------------------------------------------------------------ Pòtre / netwayaj

    /**
     * Mòd pòtre: moun nan rete klè, fon an vin flou.
     * Entansite 0..100 kontwole fòs flou a ak opasite kouch flou a.
     */
    private fun applyPortraitBlur(original: Bitmap, intensity: Int): Bitmap {
        if (intensity <= 0) return original
        val mask = subjectMask(original) ?: ovalMask(original.width, original.height)
        val blurred = blurBitmap(original, intensity)
        val result = Bitmap.createBitmap(
            original.width, original.height, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(result)
        canvas.drawBitmap(original, 0f, 0f, null)
        val blurPaint = Paint().apply {
            alpha = (intensity * 255 / 100).coerceIn(0, 255)
        }
        canvas.drawBitmap(blurred, 0f, 0f, blurPaint)
        // Sijè a klè anwo fon flou a.
        val subjectLayer = Bitmap.createBitmap(
            original.width, original.height, Bitmap.Config.ARGB_8888
        )
        val subjectCanvas = Canvas(subjectLayer)
        subjectCanvas.drawBitmap(original, 0f, 0f, null)
        val maskPaint = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        subjectCanvas.drawBitmap(mask, null, RectF(0f, 0f, original.width.toFloat(), original.height.toFloat()), maskPaint)
        canvas.drawBitmap(subjectLayer, 0f, 0f, null)
        return result
    }

    /** Mask moun nan via ML Kit; null si modèl la pa disponib (sekou oval). */
    private fun subjectMask(bitmap: Bitmap): Bitmap? {
        return try {
            val options = SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
            val segmenter = Segmentation.getClient(options)
            val image = InputImage.fromBitmap(bitmap, 0)
            val result: SegmentationMask = Tasks.await(segmenter.process(image))
            val width = result.width
            val height = result.height
            val buffer = result.buffer
            buffer.rewind()
            val pixels = IntArray(width * height)
            for (i in pixels.indices) {
                val confidence = buffer.float
                val alpha = (confidence.coerceIn(0f, 1f) * 255).roundToInt()
                pixels[i] = Color.argb(alpha, 255, 255, 255)
            }
            segmenter.close()
            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            null
        }
    }

    /** Mask sekou: sant la klè, bò yo flou gradyèlman. */
    private fun ovalMask(width: Int, height: Int): Bitmap {
        val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(mask)
        val radius = max(width, height) * 0.55f
        val paint = Paint().apply {
            shader = RadialGradient(
                width / 2f, height * 0.45f, radius,
                intArrayOf(Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        return mask
    }

    /** Flou rapid: retresi imaj la anpil, apre agrandi l ankò. */
    private fun blurBitmap(original: Bitmap, intensity: Int): Bitmap {
        val factor = 4 + intensity / 4 // 4..29
        val smallWidth = max(8, original.width / factor)
        val smallHeight = max(8, original.height / factor)
        var small = Bitmap.createScaledBitmap(original, smallWidth, smallHeight, true)
        // De pas pou flou a pi dous.
        small = Bitmap.createScaledBitmap(
            small, max(8, smallWidth / 2), max(8, smallHeight / 2), true
        )
        return Bitmap.createScaledBitmap(small, original.width, original.height, true)
    }

    /**
     * Netwaye foto a pandan n ap pran l: kontras, koulè, netete.
     * Se yon amelyorasyon otomatik senp, li pa ranplase yon bon limyè.
     */
    private fun cleanEnhance(original: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(
            original.width, original.height, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(result)
        val matrix = ColorMatrix(
            floatArrayOf(
                1.08f, 0f, 0f, 0f, -10f,
                0f, 1.08f, 0f, 0f, -10f,
                0f, 0f, 1.08f, 0f, -10f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val saturation = ColorMatrix().apply { setSaturation(1.15f) }
        matrix.postConcat(saturation)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(original, 0f, 0f, paint)
        return if (max(result.width, result.height) <= 2560) sharpen(result) else result
    }

    private fun sharpen(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val out = pixels.copyOf()
        val kernel = intArrayOf(0, -1, 0, -1, 5, -1, 0, -1, 0)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var r = 0
                var g = 0
                var b = 0
                var k = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val pixel = pixels[(y + dy) * width + (x + dx)]
                        val weight = kernel[k++]
                        r += Color.red(pixel) * weight
                        g += Color.green(pixel) * weight
                        b += Color.blue(pixel) * weight
                    }
                }
                out[y * width + x] = Color.rgb(
                    r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255)
                )
            }
        }
        return Bitmap.createBitmap(out, width, height, Bitmap.Config.ARGB_8888)
    }

    // ------------------------------------------------------------ Paramèt / mizajou

    private fun showSettings() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val cleanSwitch = Switch(this).apply {
            text = "Netwaye foto a pandan n ap pran l"
            isChecked = cleanPhoto
            setOnCheckedChangeListener { _, checked -> cleanPhoto = checked }
        }
        layout.addView(cleanSwitch)
        layout.addView(TextView(this).apply {
            text = "Flou fon an nan mòd Pòtre: $blurIntensity%"
            setPadding(0, dp(14), 0, 0)
        })
        layout.addView(SeekBar(this).apply {
            max = 100
            progress = blurIntensity
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    blurIntensity = progress
                    blurSlider.progress = progress
                    blurLabel.text = "Flou fon an: $blurIntensity%"
                }

                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        })
        layout.addView(TextView(this).apply {
            text = "NEVIALENS v$APP_VERSION mache san entènèt. " +
                "Entènèt sèvi sèlman pou mizajou.\n" +
                "Rezolisyon maksimòm (4K, megapiksèl) ak zoom optik " +
                "depann de kamera telefòn nan: app la mande pi gwo " +
                "kalite telefòn nan bay."
            setPadding(0, dp(14), 0, dp(10))
        })
        val updateButton = Button(this).apply {
            text = "🔄 Verifye mizajou"
            setOnClickListener { checkForUpdate() }
        }
        layout.addView(updateButton)
        AlertDialog.Builder(this)
            .setTitle("⚙ Paramèt NEVIALENS")
            .setView(layout)
            .setPositiveButton("Fèmen", null)
            .show()
    }

    private fun checkForUpdate() {
        toast("Ap verifye mizajou… (bezwen entènèt)")
        ioExecutor.execute {
            try {
                val connection = URL(UPDATE_API_URL).openConnection() as HttpURLConnection
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val latestTag = json.optString("tag_name").removePrefix("v")
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        if (asset.optString("name") == "Nevialens.apk") {
                            apkUrl = asset.optString("browser_download_url")
                        }
                    }
                }
                runOnUiThread {
                    when {
                        apkUrl.isNullOrEmpty() ->
                            toast("Pa gen fichye mizajou disponib pou kounye a.")
                        compareVersions(latestTag, APP_VERSION) > 0 ->
                            offerUpdate(latestTag, apkUrl)
                        else ->
                            toast("Ou deja sou dènye vèsyon an (v$APP_VERSION).")
                    }
                }
            } catch (e: Exception) {
                toast("Mizajou a pa ka verifye. Tcheke entènèt la epi reeseye.")
            }
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until max(pa.size, pb.size)) {
            val diff = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    private fun offerUpdate(version: String, apkUrl: String) {
        AlertDialog.Builder(this)
            .setTitle("Nouvo vèsyon disponib")
            .setMessage(
                "NEVIALENS v$version disponib (ou sou v$APP_VERSION). " +
                    "Telechaje epi enstale l kounye a?"
            )
            .setPositiveButton("Telechaje") { _, _ -> downloadUpdate(apkUrl) }
            .setNegativeButton("Pita", null)
            .show()
    }

    private fun downloadUpdate(apkUrl: String) {
        toast("Ap telechaje mizajou a…")
        ioExecutor.execute {
            try {
                val dir = File(cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(dir, "Nevialens.apk")
                val connection = URL(apkUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 20000
                connection.readTimeout = 60000
                connection.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output -> input.copyTo(output) }
                }
                runOnUiThread { installApk(apkFile) }
            } catch (e: Exception) {
                toast("Telechajman an echwe. Tcheke entènèt la epi reeseye.")
            }
        }
    }

    private fun installApk(apkFile: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("Enstalasyon an pa ka louvri: ${e.message}")
        }
    }

    companion object {
        private const val APP_VERSION = "1.0.1"
        private const val REQUEST_PERMISSIONS = 1001
        private const val UPDATE_API_URL =
            "https://api.github.com/repos/noelerick7/nevialens-app/releases/latest"
    }
}
