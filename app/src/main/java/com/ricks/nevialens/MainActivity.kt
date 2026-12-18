package com.ricks.nevialens

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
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
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.FocusMeteringAction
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
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * NEVIALENS v1.0.2 — kamera Android an kreyòl.
 *
 * Sa app la fè san entènèt: foto, videyo, zoom, mòd pòtre (moun nan klè,
 * fon an flou ak reglaj entansite), netwaye foto. Entènèt sèvi sèlman
 * pou bouton Mizajou a nan Paramèt.
 *
 * Limit onèt: rezolisyon maksimòm (4K, megapiksèl) ak zoom optik depann
 * de kamera telefòn nan. App la mande pi gwo kalite telefòn nan bay epi
 * li montre rezolisyon reyèl foto a apre chak kaptir.
 */
@androidx.camera.camera2.interop.ExperimentalCamera2Interop
class MainActivity : ComponentActivity(), SensorEventListener {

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
    private lateinit var overlayView: CameraOverlayView
    private lateinit var countdownText: TextView
    private lateinit var controlPanel: LinearLayout
    private lateinit var panelTitle: TextView
    private lateinit var panelOptions: LinearLayout
    private lateinit var flashButton: Button
    private lateinit var aspectButton: Button
    private lateinit var timerButton: Button
    private lateinit var histogramButton: Button
    private lateinit var gridButton: Button
    private lateinit var wbButton: Button
    private lateinit var focusButton: Button
    private lateinit var meterButton: Button
    private lateinit var autoButton: Button
    private lateinit var isoButton: Button
    private lateinit var videoButton: Button
    private val mainHandler = Handler(Looper.getMainLooper())
    private var sensorManager: SensorManager? = null
    private var aspectIndex = 0 // 0=Full, 1=4:3, 2=16:9, 3=1:1
    private var timerSeconds = 0
    private var gridOn = false
    private var histogramOn = false
    private var wbMode = CaptureRequest.CONTROL_AWB_MODE_AUTO
    private var wbLabel = "Auto"
    private var focusTapEnabled = true
    private var meterMode = 0 // 0=Auto AF+AE, 1=Spot AE, 2=Center
    private var isoManual = false
    private var isoValue = 800
    private var isoMin = 100
    private var isoMax = 3200
    private var exposureIndex = 0
    private var exposureMin = 0
    private var exposureMax = 0
    private var countdownRunning = false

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

    override fun onResume() {
        super.onResume()
        sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.also {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensorManager?.unregisterListener(this)
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (recording == null) {
            buildUi()
            if (hasCameraPermission()) bindCamera()
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        if (::overlayView.isInitialized && histogramOn) {
            val x = event.values.getOrElse(0) { 0f }
            val y = event.values.getOrElse(1) { 0f }
            overlayView.rollDegrees = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
            overlayView.invalidate()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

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
        setBackgroundColor(Color.TRANSPARENT)
        textSize = 13f
        isAllCaps = false
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }

    private fun iconButton(text: String, description: String): Button =
        darkButton(text).apply {
            textSize = 19f
            contentDescription = description
            minWidth = dp(48)
            minimumWidth = dp(48)
            minHeight = dp(48)
            minimumHeight = dp(48)
        }

    private fun proLabel(text: String): Button = darkButton(text).apply {
        textSize = 12f
        gravity = Gravity.CENTER
        minHeight = dp(46)
        minimumHeight = dp(46)
    }

    private fun railLayout(landscape: Boolean): LinearLayout = LinearLayout(this).apply {
        orientation = if (landscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.BLACK)
        setPadding(dp(4), dp(4), dp(4), dp(4))
    }

    private fun addRailButton(parent: LinearLayout, button: Button, landscape: Boolean) {
        val params = if (landscape) {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        } else {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        parent.addView(button, params)
    }

    private fun buildLeftRail(landscape: Boolean): LinearLayout {
        val rail = railLayout(landscape)
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo)
            contentDescription = "Logo NEVIALENS"
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        if (landscape) {
            rail.addView(logo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)))
        } else {
            rail.addView(logo, LinearLayout.LayoutParams(dp(42), dp(42)))
        }
        val menu = iconButton("☰", "Menu").apply { setOnClickListener { showMenu() } }
        flashButton = iconButton("⚡", "Flash").apply {
            setOnClickListener {
                flashOn = !flashOn
                applyFlash()
                refreshProUi()
                toast(if (flashOn) "Flash aktive" else "Flash dezaktive")
            }
        }
        aspectButton = iconButton("▭", "Aspect ratio").apply {
            setOnClickListener { showAspectPanel() }
        }
        timerButton = iconButton("◷", "Timer").apply {
            setOnClickListener { showTimerPanel() }
        }
        histogramButton = iconButton("📊", "Histogram ak nivo").apply {
            textSize = 16f
            setOnClickListener {
                histogramOn = !histogramOn
                overlayView.showHistogram = histogramOn
                overlayView.showLevel = histogramOn
                overlayView.invalidate()
                refreshProUi()
                if (histogramOn) scheduleHistogram()
            }
        }
        gridButton = iconButton("▦", "Grid").apply {
            setOnClickListener {
                gridOn = !gridOn
                overlayView.showGrid = gridOn
                overlayView.invalidate()
                refreshProUi()
            }
        }
        listOf(menu, flashButton, aspectButton, timerButton, histogramButton, gridButton)
            .forEach { addRailButton(rail, it, landscape) }
        return rail
    }

    private fun buildRightRail(landscape: Boolean): LinearLayout {
        val rail = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        wbButton = proLabel("WB\nAuto").apply { setOnClickListener { showWbPanel() } }
        focusButton = proLabel("Focus\nAuto").apply { setOnClickListener { showFocusPanel() } }
        meterButton = proLabel("Meter\nAuto").apply { setOnClickListener { showMeterPanel() } }
        autoButton = proLabel("◉\nAuto").apply { setOnClickListener { showAutoPanel() } }
        isoButton = proLabel("ISO\nAuto").apply { setOnClickListener { showIsoPanel() } }

        val photoBtn = iconButton("📷", "Foto")
        val videoModeBtn = iconButton("🎬", "Videyo")
        val portraitBtn = iconButton("🧑", "Pòtre")
        modeButtons = mapOf(
            Mode.PHOTO to photoBtn,
            Mode.VIDEO to videoModeBtn,
            Mode.PORTRAIT to portraitBtn
        )
        photoBtn.setOnClickListener { setMode(Mode.PHOTO) }
        videoModeBtn.setOnClickListener { setMode(Mode.VIDEO) }
        portraitBtn.setOnClickListener { setMode(Mode.PORTRAIT) }
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(photoBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(videoModeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(portraitBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        videoButton = iconButton("▶", "Videyo / anrejistre").apply {
            setOnClickListener {
                if (mode != Mode.VIDEO) setMode(Mode.VIDEO) else onCaptureClicked()
            }
        }
        val galleryButton = iconButton("🖼", "Galri").apply {
            textSize = 16f
            setOnClickListener { openGallery() }
        }
        val switchButton = iconButton("🔄", "Chanje kamera").apply {
            textSize = 16f
            setOnClickListener {
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
                if (recording == null) bindCamera()
            }
        }
        val settingsButton = iconButton("⚙", "Paramèt").apply {
            setOnClickListener { showSettings() }
        }
        val backButton = iconButton("◁", "Retou").apply {
            setOnClickListener { finish() }
        }

        captureButton = Button(this).apply {
            text = "●"
            textSize = 24f
            setTextColor(Color.rgb(255, 193, 7))
            contentDescription = "Pran foto / anrejistre"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(45, 38, 8))
                setStroke(dp(5), Color.rgb(255, 193, 7))
            }
            setOnClickListener { onCaptureClicked() }
        }
        zoomLabel = TextView(this).apply {
            text = "1×"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setOnClickListener {
                val next = when {
                    currentZoom < 1.9f -> 2f
                    currentZoom < 2.9f -> 3f
                    currentZoom < 4.9f -> 5f
                    else -> 1f
                }
                setZoom(next)
            }
        }
        zoomSlider = SeekBar(this).apply {
            max = 1000
            progress = 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) setZoom(1f + (maxZoom - 1f) * (progress / 1000f), fromSlider = true)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }

        if (landscape) {
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            listOf(wbButton, focusButton, meterButton, autoButton, isoButton).forEach {
                labels.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            }
            labels.addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
            rail.addView(labels, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            actions.addView(videoButton, LinearLayout.LayoutParams(dp(56), dp(48)))
            val galleryRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(galleryButton, LinearLayout.LayoutParams(dp(42), dp(44)))
                addView(switchButton, LinearLayout.LayoutParams(dp(42), dp(44)))
            }
            actions.addView(galleryRow)
            actions.addView(
                captureButton,
                LinearLayout.LayoutParams(dp(76), dp(76)).apply {
                    topMargin = dp(4); bottomMargin = dp(4)
                }
            )
            actions.addView(zoomLabel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(24)))
            actions.addView(zoomSlider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28)))
            val bottomRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(settingsButton, LinearLayout.LayoutParams(dp(42), dp(44)))
                addView(backButton, LinearLayout.LayoutParams(dp(42), dp(44)))
            }
            actions.addView(bottomRow)
            rail.addView(actions, LinearLayout.LayoutParams(dp(92), LinearLayout.LayoutParams.MATCH_PARENT))
        } else {
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            listOf(wbButton, focusButton, meterButton, autoButton, isoButton).forEach {
                labels.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            rail.addView(labels)
            rail.addView(modeRow)
            val shutterRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(galleryButton, LinearLayout.LayoutParams(0, dp(52), 1f))
                addView(switchButton, LinearLayout.LayoutParams(0, dp(52), 1f))
                addView(videoButton, LinearLayout.LayoutParams(0, dp(52), 1f))
                addView(captureButton, LinearLayout.LayoutParams(dp(76), dp(76)))
                addView(zoomLabel, LinearLayout.LayoutParams(0, dp(52), 1f))
                addView(settingsButton, LinearLayout.LayoutParams(0, dp(52), 1f))
                addView(backButton, LinearLayout.LayoutParams(0, dp(52), 1f))
            }
            rail.addView(shutterRow)
            rail.addView(zoomSlider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(30)))
        }
        return rail
    }

    private fun buildUi() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val content = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val previewContainer = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        previewView = PreviewView(this).apply {
            scaleType = if (aspectIndex == 0) {
                PreviewView.ScaleType.FILL_CENTER
            } else {
                PreviewView.ScaleType.FIT_CENTER
            }
        }
        previewContainer.addView(
            previewView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        overlayView = CameraOverlayView(this).apply {
            showGrid = gridOn
            showHistogram = histogramOn
            showLevel = histogramOn
            isClickable = false
            isFocusable = false
        }
        previewContainer.addView(
            overlayView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val pinch = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    setZoom(currentZoom * detector.scaleFactor)
                    return true
                }
            }
        )
        val tapDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    if (focusTapEnabled) focusAt(e.x, e.y)
                    return true
                }
            }
        )
        previewView.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            if (event.pointerCount == 1) tapDetector.onTouchEvent(event)
            true
        }

        infoText = TextView(this).apply {
            text = if (bindingReady) "NEVIALENS pare" else "Ap louvri kamera a…"
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        previewContainer.addView(
            infoText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = dp(8) }
        )

        countdownText = TextView(this).apply {
            textSize = 72f
            setTextColor(Color.rgb(255, 193, 7))
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        previewContainer.addView(
            countdownText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        blurRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            visibility = View.GONE
        }
        blurLabel = TextView(this).apply {
            text = "Flou fon an: $blurIntensity%"
            setTextColor(Color.WHITE)
            textSize = 12f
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
        blurRow.addView(blurSlider, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        previewContainer.addView(
            blurRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply { bottomMargin = dp(38) }
        )

        controlPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(225, 5, 7, 13))
            setPadding(dp(12), dp(8), dp(12), dp(10))
            visibility = View.GONE
        }
        val panelHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        panelTitle = TextView(this).apply {
            setTextColor(Color.rgb(255, 193, 7))
            textSize = 15f
        }
        panelHeader.addView(panelTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panelHeader.addView(iconButton("✕", "Fèmen").apply {
            setOnClickListener { controlPanel.visibility = View.GONE }
        })
        controlPanel.addView(panelHeader)
        panelOptions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        controlPanel.addView(panelOptions)
        previewContainer.addView(
            controlPanel,
            FrameLayout.LayoutParams(
                if (landscape) dp(300) else FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                if (landscape) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM
            ).apply {
                leftMargin = dp(10); rightMargin = dp(10); bottomMargin = dp(10)
            }
        )

        val leftRail = buildLeftRail(landscape)
        val rightRail = buildRightRail(landscape)
        if (landscape) {
            content.addView(leftRail, LinearLayout.LayoutParams(dp(62), LinearLayout.LayoutParams.MATCH_PARENT))
            content.addView(previewContainer, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            content.addView(rightRail, LinearLayout.LayoutParams(dp(178), LinearLayout.LayoutParams.MATCH_PARENT))
        } else {
            content.addView(leftRail, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58)))
            content.addView(previewContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            content.addView(rightRail, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        root.addView(content, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)
        refreshModeUi()
        refreshProUi()
        syncZoomUi()
        if (histogramOn) scheduleHistogram()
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
        if (!::modeButtons.isInitialized) return
        modeButtons.forEach { (m, btn) ->
            btn.setTextColor(if (m == mode) Color.rgb(255, 193, 7) else Color.WHITE)
            btn.setBackgroundColor(
                if (m == mode) Color.argb(90, 255, 193, 7) else Color.TRANSPARENT
            )
        }
        if (::blurRow.isInitialized) {
            blurRow.visibility = if (mode == Mode.PORTRAIT) View.VISIBLE else View.GONE
        }
        if (::captureButton.isInitialized) {
            captureButton.text = if (mode == Mode.VIDEO && recording != null) "■" else "●"
            captureButton.setTextColor(
                if (mode == Mode.VIDEO) Color.rgb(255, 82, 82) else Color.rgb(255, 193, 7)
            )
            captureButton.contentDescription = when (mode) {
                Mode.PHOTO -> "Pran foto"
                Mode.PORTRAIT -> "Pran pòtre"
                Mode.VIDEO -> if (recording != null) "Kanpe videyo a" else "Kòmanse videyo"
            }
        }
        if (::videoButton.isInitialized) {
            videoButton.text = if (mode == Mode.VIDEO && recording != null) "■" else "▶"
            videoButton.setTextColor(
                if (mode == Mode.VIDEO) Color.rgb(255, 82, 82) else Color.WHITE
            )
        }
    }

    private fun aspectLabel(): String = when (aspectIndex) {
        1 -> "4:3"
        2 -> "16:9"
        3 -> "1:1"
        else -> "Full"
    }

    private fun meterLabel(): String = when (meterMode) {
        1 -> "Spot"
        2 -> "Center"
        else -> "Auto"
    }

    private fun refreshProUi() {
        if (::flashButton.isInitialized) {
            flashButton.setTextColor(if (flashOn) Color.rgb(255, 193, 7) else Color.WHITE)
        }
        if (::aspectButton.isInitialized) {
            aspectButton.text = when (aspectIndex) {
                1 -> "4:3"; 2 -> "16:9"; 3 -> "1:1"; else -> "▭"
            }
            aspectButton.textSize = if (aspectIndex == 0) 19f else 11f
        }
        if (::timerButton.isInitialized) {
            timerButton.text = if (timerSeconds == 0) "◷" else "${timerSeconds}s"
            timerButton.textSize = if (timerSeconds == 0) 19f else 12f
            timerButton.setTextColor(if (timerSeconds > 0) Color.rgb(255, 193, 7) else Color.WHITE)
        }
        if (::histogramButton.isInitialized) {
            histogramButton.setTextColor(if (histogramOn) Color.rgb(255, 193, 7) else Color.WHITE)
        }
        if (::gridButton.isInitialized) {
            gridButton.setTextColor(if (gridOn) Color.rgb(255, 193, 7) else Color.WHITE)
        }
        if (::wbButton.isInitialized) wbButton.text = "WB\n$wbLabel"
        if (::focusButton.isInitialized) {
            focusButton.text = "Focus\n${if (focusTapEnabled) "Tap" else "Auto"}"
        }
        if (::meterButton.isInitialized) meterButton.text = "Meter\n${meterLabel()}"
        if (::autoButton.isInitialized) {
            val manual = isoManual || wbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO || exposureIndex != 0
            autoButton.text = if (manual) "◉\nManuel" else "◉\nAuto"
            autoButton.setTextColor(if (manual) Color.rgb(255, 193, 7) else Color.WHITE)
        }
        if (::isoButton.isInitialized) {
            isoButton.text = "ISO\n${if (isoManual) isoValue.toString() else "Auto"}"
        }
    }

    private fun showPanel(title: String) {
        panelTitle.text = title
        panelOptions.removeAllViews()
        controlPanel.visibility = View.VISIBLE
    }

    private fun panelButton(text: String, action: () -> Unit) {
        panelOptions.addView(darkButton(text).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(70, 255, 255, 255))
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
        ).apply { topMargin = dp(4) })
    }

    private fun panelSlider(
        label: String,
        min: Int,
        max: Int,
        value: Int,
        onChange: (Int) -> Unit
    ) {
        val text = TextView(this).apply {
            this.text = "$label: $value"
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(0, dp(8), 0, 0)
        }
        panelOptions.addView(text)
        panelOptions.addView(SeekBar(this).apply {
            this.max = max(1, max - min)
            progress = (value - min).coerceIn(0, this.max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val newValue = min + progress
                    text.text = "$label: $newValue"
                    onChange(newValue)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        })
    }

    private fun showMenu() {
        val items = arrayOf(
            "📷 Foto", "🎬 Videyo", "🧑 Pòtre (photoshoot)",
            "Rezolisyon: ${resolutionLabel()}",
            "Netwaye foto: ${if (cleanPhoto) "Aktive" else "Dezaktive"}",
            "🔄 Chanje kamera", "⚙ Paramèt / Mizajou"
        )
        AlertDialog.Builder(this)
            .setTitle("NEVIALENS")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> setMode(Mode.PHOTO)
                    1 -> setMode(Mode.VIDEO)
                    2 -> setMode(Mode.PORTRAIT)
                    3 -> showResolutionPanel()
                    4 -> {
                        cleanPhoto = !cleanPhoto
                        toast(if (cleanPhoto) "Netwaye foto aktive" else "Netwaye foto dezaktive")
                    }
                    5 -> {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else CameraSelector.LENS_FACING_BACK
                        if (recording == null) bindCamera()
                    }
                    6 -> showSettings()
                }
            }
            .show()
    }

    private fun showResolutionPanel() {
        showPanel("Rezolisyon")
        listOf("Maksimòm", "4K", "1080p", "720p").forEachIndexed { index, label ->
            panelButton((if (index == resolutionIndex) "● " else "○ ") + label) {
                resolutionIndex = index
                controlPanel.visibility = View.GONE
                if (recording == null) bindCamera()
            }
        }
    }

    private fun showAspectPanel() {
        showPanel("Aspect ratio")
        listOf("Full", "4:3", "16:9", "1:1").forEachIndexed { index, label ->
            panelButton((if (index == aspectIndex) "● " else "○ ") + label) {
                aspectIndex = index
                previewView.scaleType = if (index == 0) {
                    PreviewView.ScaleType.FILL_CENTER
                } else PreviewView.ScaleType.FIT_CENTER
                refreshProUi()
                controlPanel.visibility = View.GONE
                if (recording == null) bindCamera()
            }
        }
    }

    private fun showTimerPanel() {
        showPanel("Timer")
        listOf(0, 3, 5, 10).forEach { seconds ->
            panelButton((if (seconds == timerSeconds) "● " else "○ ") +
                if (seconds == 0) "San timer" else "$seconds segonn") {
                timerSeconds = seconds
                refreshProUi()
                controlPanel.visibility = View.GONE
            }
        }
    }

    private fun showWbPanel() {
        showPanel("WB — balans blan")
        val modes = listOf(
            "Auto" to CaptureRequest.CONTROL_AWB_MODE_AUTO,
            "Incandescent" to CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,
            "Fluorescent" to CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT,
            "Daylight" to CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
            "Cloudy" to CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
            "Shade" to CaptureRequest.CONTROL_AWB_MODE_SHADE
        )
        modes.forEach { (label, value) ->
            panelButton((if (value == wbMode) "● " else "○ ") + label) {
                wbMode = value
                wbLabel = label
                applyManualControls()
                refreshProUi()
            }
        }
    }

    private fun showFocusPanel() {
        showPanel("Focus")
        panelButton("◎ Fokus nan sant la kounye a") {
            focusAt(previewView.width / 2f, previewView.height / 2f)
        }
        panelButton(if (focusTapEnabled) "● Tape ekran an pou fokus" else "○ Tape ekran an pou fokus") {
            focusTapEnabled = !focusTapEnabled
            refreshProUi()
            showFocusPanel()
        }
        panelOptions.addView(TextView(this).apply {
            text = "Tape sou sijè a nan preview a pou fokus ak mezi limyè."
            setTextColor(Color.LTGRAY)
            textSize = 12f
            setPadding(0, dp(8), 0, 0)
        })
    }

    private fun showMeterPanel() {
        showPanel("Meter — mezi limyè")
        listOf("Auto (focus + limyè)", "Spot (limyè sèlman)", "Center (sant la)").forEachIndexed { index, label ->
            panelButton((if (index == meterMode) "● " else "○ ") + label) {
                meterMode = index
                refreshProUi()
                if (index == 2) focusAt(previewView.width / 2f, previewView.height / 2f)
            }
        }
    }

    private fun showAutoPanel() {
        showPanel("Auto / Ekspozisyon")
        panelButton("↺ Remete tout an Auto") {
            wbMode = CaptureRequest.CONTROL_AWB_MODE_AUTO
            wbLabel = "Auto"
            isoManual = false
            exposureIndex = 0
            applyManualControls()
            applyExposure()
            refreshProUi()
            showAutoPanel()
        }
        if (exposureMax > exposureMin) {
            panelSlider("Ekspozisyon (EV index)", exposureMin, exposureMax, exposureIndex) {
                exposureIndex = it
                applyExposure()
                refreshProUi()
            }
        } else {
            panelOptions.addView(TextView(this).apply {
                text = "Kamera sa a pa bay reglaj ekspozisyon EV."
                setTextColor(Color.LTGRAY)
                textSize = 12f
            })
        }
    }

    private fun showIsoPanel() {
        showPanel("ISO")
        panelButton(if (!isoManual) "● ISO Auto" else "○ ISO Auto") {
            isoManual = false
            applyManualControls()
            refreshProUi()
            showIsoPanel()
        }
        panelSlider("ISO manuel", isoMin, isoMax, isoValue.coerceIn(isoMin, isoMax)) {
            isoValue = it
            isoManual = true
            applyManualControls()
            refreshProUi()
        }
        panelOptions.addView(TextView(this).apply {
            text = "ISO manuel depann de kamera a; ekspozisyon an rete apeprè 1/60."
            setTextColor(Color.LTGRAY)
            textSize = 12f
            setPadding(0, dp(6), 0, 0)
        })
    }

    private fun openGallery() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
            })
        } catch (e: Exception) {
            toast("Galri a pa ka louvri sou telefòn sa a.")
        }
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        if (previewView.width == 0 || previewView.height == 0) return
        try {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val flags = when (meterMode) {
                1 -> FocusMeteringAction.FLAG_AE
                else -> FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
            }
            val action = FocusMeteringAction.Builder(point, flags)
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            cam.cameraControl.startFocusAndMetering(action)
            overlayView.focusX = x
            overlayView.focusY = y
            overlayView.focusUntilMs = System.currentTimeMillis() + 1200
            overlayView.invalidate()
            mainHandler.postDelayed({ overlayView.invalidate() }, 1250)
        } catch (e: Exception) {
            toast("Fokus la pa disponib: ${e.message}")
        }
    }

    private fun applyManualControls() {
        val cam = camera ?: return
        try {
            val builder = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, wbMode)
            if (isoManual) {
                builder
                    .setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_MODE,
                        CaptureRequest.CONTROL_AE_MODE_OFF
                    )
                    .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, isoValue)
                    .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, 16_666_666L)
            } else {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
            }
            Camera2CameraControl.from(cam.cameraControl).captureRequestOptions = builder.build()
        } catch (e: Exception) {
            // Gen kamera ki refize opsyon manuel yo; app la kontinye an Auto.
        }
    }

    private fun applyExposure() {
        val cam = camera ?: return
        try {
            if (cam.cameraInfo.exposureState.isExposureCompensationSupported) {
                cam.cameraControl.setExposureCompensationIndex(
                    exposureIndex.coerceIn(exposureMin, exposureMax)
                )
            }
        } catch (e: Exception) {
            // Ekspozisyon EV pa disponib sou kamera sa a.
        }
    }

    private fun scheduleHistogram() {
        mainHandler.postDelayed({
            if (!histogramOn || !::previewView.isInitialized) return@postDelayed
            try {
                val bitmap = previewView.bitmap
                if (bitmap != null) {
                    val small = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
                    val bins = IntArray(32)
                    for (yy in 0 until small.height) {
                        for (xx in 0 until small.width) {
                            val pixel = small.getPixel(xx, yy)
                            val luminance = (
                                Color.red(pixel) * 0.299 +
                                    Color.green(pixel) * 0.587 +
                                    Color.blue(pixel) * 0.114
                                ).roundToInt().coerceIn(0, 255)
                            bins[luminance / 8]++
                        }
                    }
                    overlayView.histogram = bins
                    overlayView.invalidate()
                }
            } catch (e: Exception) {
                // Histogram la se yon èd vizyèl; li pa dwe bloke kamera a.
            }
            scheduleHistogram()
        }, 600)
    }

    private inner class CameraOverlayView(context: android.content.Context) : View(context) {
        var showGrid = false
        var showHistogram = false
        var showLevel = false
        var rollDegrees = 0f
        var histogram: IntArray? = null
        var focusX = -1f
        var focusY = -1f
        var focusUntilMs = 0L

        private val linePaint = Paint().apply {
            color = Color.argb(170, 255, 255, 255)
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        private val yellowPaint = Paint().apply {
            color = Color.rgb(255, 193, 7)
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        private val fillPaint = Paint().apply {
            color = Color.argb(150, 255, 193, 7)
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (showGrid) {
                for (i in 1..2) {
                    val x = width * i / 3f
                    val y = height * i / 3f
                    canvas.drawLine(x, 0f, x, height.toFloat(), linePaint)
                    canvas.drawLine(0f, y, width.toFloat(), y, linePaint)
                }
            }
            if (showLevel) {
                val cx = width / 2f
                val cy = height / 2f
                val length = min(width, height) * 0.28f
                canvas.save()
                canvas.rotate(-rollDegrees, cx, cy)
                canvas.drawLine(cx - length, cy, cx + length, cy, yellowPaint)
                canvas.restore()
                canvas.drawCircle(cx, cy, dp(4).toFloat(), yellowPaint)
            }
            val bins = histogram
            if (showHistogram && bins != null) {
                val boxWidth = dp(150).toFloat()
                val boxHeight = dp(54).toFloat()
                val left = dp(10).toFloat()
                val bottom = height - dp(48).toFloat()
                val maxBin = max(1, bins.maxOrNull() ?: 1)
                val barWidth = boxWidth / bins.size
                for (i in bins.indices) {
                    val barHeight = boxHeight * bins[i] / maxBin
                    canvas.drawRect(
                        left + i * barWidth,
                        bottom - barHeight,
                        left + (i + 1) * barWidth - 1f,
                        bottom,
                        fillPaint
                    )
                }
            }
            if (System.currentTimeMillis() < focusUntilMs && focusX >= 0f) {
                val radius = dp(34).toFloat()
                canvas.drawRect(
                    focusX - radius, focusY - radius,
                    focusX + radius, focusY + radius,
                    yellowPaint
                )
            }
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
                val previewBuilder = Preview.Builder()
                when (aspectIndex) {
                    1 -> previewBuilder.setTargetAspectRatio(AspectRatio.RATIO_4_3)
                    2 -> previewBuilder.setTargetAspectRatio(AspectRatio.RATIO_16_9)
                }
                previewView.display?.rotation?.let { previewBuilder.setTargetRotation(it) }
                val preview = previewBuilder.build().also {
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
                    videoCapture = VideoCapture.withOutput(recorder).also { capture ->
                        previewView.display?.rotation?.let { capture.targetRotation = it }
                    }
                    imageCapture = null
                    provider.bindToLifecycle(this, selector, preview, videoCapture)
                } else {
                    val builder = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    targetSize()?.let { builder.setTargetResolution(it) }
                    when (aspectIndex) {
                        1 -> builder.setTargetAspectRatio(AspectRatio.RATIO_4_3)
                        2 -> builder.setTargetAspectRatio(AspectRatio.RATIO_16_9)
                    }
                    previewView.display?.rotation?.let { builder.setTargetRotation(it) }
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
                try {
                    val range = Camera2CameraInfo.from(camera!!.cameraInfo)
                        .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                    if (range != null) {
                        isoMin = range.lower
                        isoMax = range.upper
                        isoValue = isoValue.coerceIn(isoMin, isoMax)
                    }
                } catch (e: Exception) {
                    // Range ISO pa disponib; valè defo yo rete.
                }
                val exposureState = camera?.cameraInfo?.exposureState
                if (exposureState != null && exposureState.isExposureCompensationSupported) {
                    exposureMin = exposureState.exposureCompensationRange.lower
                    exposureMax = exposureState.exposureCompensationRange.upper
                    exposureIndex = exposureIndex.coerceIn(exposureMin, exposureMax)
                } else {
                    exposureMin = 0
                    exposureMax = 0
                    exposureIndex = 0
                }
                applyManualControls()
                applyExposure()
                refreshProUi()
                infoText.text =
                    "Rezolisyon: ${resolutionLabel()} • ${aspectLabel()} • Zoom maksimòm: " +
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
        zoomLabel.text = if (currentZoom <= 1.05f) "1×" else
            String.format(Locale.US, "%.1f×", currentZoom)
        if (!fromSlider && maxZoom > 1f) {
            zoomSlider.progress = (((currentZoom - 1f) / (maxZoom - 1f)) * 1000).roundToInt()
        }
    }

    private fun onCaptureClicked() {
        if (countdownRunning) return
        if (timerSeconds > 0 && recording == null) {
            countdownRunning = true
            var remaining = timerSeconds
            countdownText.visibility = View.VISIBLE
            countdownText.text = remaining.toString()
            val tick = object : Runnable {
                override fun run() {
                    remaining--
                    if (remaining > 0) {
                        countdownText.text = remaining.toString()
                        mainHandler.postDelayed(this, 1000)
                    } else {
                        countdownText.visibility = View.GONE
                        countdownRunning = false
                        performCapture()
                    }
                }
            }
            mainHandler.postDelayed(tick, 1000)
        } else {
            performCapture()
        }
    }

    private fun performCapture() {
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
                            var bitmap = cropToAspect(loadBitmapUpright(tempFile))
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

    private fun cropToAspect(original: Bitmap): Bitmap {
        val targetRatio = when (aspectIndex) {
            1 -> if (original.width >= original.height) 4f / 3f else 3f / 4f
            2 -> if (original.width >= original.height) 16f / 9f else 9f / 16f
            3 -> 1f
            else -> return original
        }
        val currentRatio = original.width.toFloat() / original.height.toFloat()
        if (kotlin.math.abs(currentRatio - targetRatio) < 0.01f) return original
        return if (currentRatio > targetRatio) {
            val newWidth = (original.height * targetRatio).roundToInt().coerceAtLeast(1)
            Bitmap.createBitmap(
                original, (original.width - newWidth) / 2, 0, newWidth, original.height
            )
        } else {
            val newHeight = (original.width / targetRatio).roundToInt().coerceAtLeast(1)
            Bitmap.createBitmap(
                original, 0, (original.height - newHeight) / 2, original.width, newHeight
            )
        }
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
        layout.addView(Button(this).apply {
            text = "Rezolisyon: ${resolutionLabel()}"
            setOnClickListener { showResolutionPanel() }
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
        private const val APP_VERSION = "1.0.2"
        private const val REQUEST_PERMISSIONS = 1001
        private const val UPDATE_API_URL =
            "https://api.github.com/repos/noelerick7/nevialens-app/releases/latest"
    }
}
