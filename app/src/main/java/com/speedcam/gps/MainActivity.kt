package com.speedcam.gps

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.app.AlertDialog
import android.widget.EditText
import android.widget.Toast
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import android.util.Rational
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.camera.core.Preview
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.Locale

/** MVP: rear-camera video + microphone + live GPS HUD. Does not request audio focus. */
class MainActivity : ComponentActivity() {
    private data class CameraLens(
        val cameraId: String,
        val logicalCameraId: String,
        val facing: Int,
        val physical: Boolean,
        val label: String,
        val focalEquivalentMm: Float,
    )

    private lateinit var previewView: PreviewView
    private lateinit var selfiePreview: PreviewView
    private lateinit var cameraModeButton: Button
    private lateinit var qualityButton: Button
    private lateinit var lensButton: Button
    private var cameraLenses: List<CameraLens> = emptyList()
    private var selectedCameraId: String? = null
    private var selectedLensFacing = CameraSelector.LENS_FACING_BACK
    private var selectedLensPhysical = false
    private var frontCapture: VideoCapture<Recorder>? = null
    private var frontRecording: Recording? = null
    private var dualEnabled = true
    private var concurrentSupported = false
    private lateinit var speedText: TextView
    private lateinit var effectStudio: EffectStudio
    private lateinit var effectTint: View
    private lateinit var frameText: TextView
    private lateinit var stickerText: TextView
    private var currentKmh = 0.0
    private lateinit var statusText: TextView
    private lateinit var recordButton: Button
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private val locationClient by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val locationSamples = mutableListOf<String>()
    private var lastVideoUri: android.net.Uri? = null
    private var startElapsed = 0L
    private var lastPoint: android.location.Location? = null
    private var distanceMeters = 0.0
    private var recordingDual = false
    private val stabilizer by lazy { StabilizedVideoExporter(applicationContext) }
    private lateinit var challengesText: TextView
    private val challengeEngine by lazy { ChallengeEngine(this) }
    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val kmh = if (loc.hasSpeed()) (loc.speed * 3.6).coerceAtLeast(0.0) else 0.0
            currentKmh = kmh
            updateHud(effectStudio.style)
            if (recording != null) {
                val previous = lastPoint
                if (previous != null && loc.accuracy <= 35f && previous.accuracy <= 35f &&
                    loc.time > previous.time && loc.time - previous.time <= 10000L &&
                    loc.distanceTo(previous) < 100f && kmh < 130.0) {
                    distanceMeters += loc.distanceTo(previous)
                }
                lastPoint = loc
                val elapsed = SystemClock.elapsedRealtime() - startElapsed
                locationSamples.add("$elapsed,${loc.time},${loc.latitude},${loc.longitude},${String.format(Locale.US,"%.2f",kmh)},${loc.accuracy}")
            }
        }
    }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.CAMERA] == true) bindCamera()
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true || granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true) startLocation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.rgb(12, 13, 17)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        effectStudio = EffectStudio(this) { updateHud(it) }
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        selfiePreview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        speedText = TextView(this).apply {
            text = "--"
            textSize = 48f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            letterSpacing = -0.04f
        }
        statusText = TextView(this).apply {
            text = "Kamera startar…"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.parseColor("#CC17191F"), dp(24).toFloat())
        }
        recordButton = Button(this).apply {
            text = "STARTA INSPELNING"
            textSize = 14f
            letterSpacing = 0.06f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(18), 0, dp(18), 0)
            stateListAnimator = null
            background = rounded(Color.parseColor("#D8323F"), dp(18).toFloat())
            elevation = dp(3).toFloat()
            setOnClickListener { if (recording == null) startRecording() else stopRecording() }
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(previewView, FrameLayout.LayoutParams(-1, -1))

        effectTint = View(this).apply { isClickable = false }
        root.addView(effectTint, FrameLayout.LayoutParams(-1, -1))

        // Soft edge shading keeps the camera readable without covering the live picture.
        val shade = View(this).apply {
            isClickable = false
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x99090A0E.toInt(), 0x00090A0E, 0x00090A0E, 0xE6090A0E.toInt())
            )
        }
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))

        frameText = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 13f; setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.08f; setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(frameText, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(18); topMargin = dp(62)
        })
        stickerText = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 22f; setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(stickerText, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "SPEEDCAM"
            textSize = 19f
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        brand.addView(TextView(this).apply {
            text = "GPS CAMERA"
            textSize = 9f
            letterSpacing = 0.22f
            setTextColor(Color.parseColor("#B9BBC2"))
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(statusText)
        root.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(31) })

        val speedCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(10), dp(22), dp(12))
            background = rounded(Color.parseColor("#B313151B"), dp(22).toFloat(), Color.parseColor("#55FFFFFF"), dp(1))
            elevation = dp(4).toFloat()
        }
        speedCard.addView(speedText)
        speedCard.addView(TextView(this).apply {
            text = "KM/H  ·  LIVE GPS"
            textSize = 10f
            letterSpacing = 0.17f
            setTextColor(Color.parseColor("#D2D3D8"))
            gravity = Gravity.CENTER
        })
        root.addView(speedCard, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(100)
        })

        val pipFrame = FrameLayout(this).apply {
            background = rounded(Color.parseColor("#181A20"), dp(16).toFloat(), Color.parseColor("#DDFFFFFF"), dp(2))
            clipToOutline = true
            elevation = dp(5).toFloat()
        }
        pipFrame.addView(selfiePreview, FrameLayout.LayoutParams(-1, -1))
        root.addView(pipFrame, FrameLayout.LayoutParams(dp(104), dp(142), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(103); rightMargin = dp(16)
        })

        cameraModeButton = Button(this).apply {
            text = if (dualEnabled) "DUBBELKAMERA" else "ENKELKAMERA"
            isAllCaps = false
            setOnClickListener { if (recording == null) { dualEnabled = !dualEnabled; bindCamera() } }
        }
        qualityButton = Button(this).apply {
            text = qualityButtonLabel()
            isAllCaps = false
            setOnClickListener { showVideoQualitySettings() }
        }
        lensButton = Button(this).apply {
            text = "LINS"
            isAllCaps = false
            setOnClickListener { showCameraLensPicker() }
        }
        styleUtilityButton(cameraModeButton)
        styleUtilityButton(qualityButton)
        styleUtilityButton(lensButton)

        challengesText = TextView(this).apply {
            setTextColor(Color.parseColor("#BFC1C8"))
            textSize = 11f
            text = "Redo för nästa tur"
            setPadding(dp(2), 0, dp(2), dp(8))
        }
        val challengesButton = actionChip("Utmaningar", "♢") { showChallenges() }
        val studioButton = actionChip("Effekter", "✦") { effectStudio.open() }
        val profilesButton = actionChip("Profiler", "▤") { effectStudio.showProfiles() }
        val shareButton = actionChip("Dela video", "↗") { shareLatestVideo() }
        val liveButton = actionChip("Live", "●") { showLiveSettings() }
        val stabilizationButton = actionChip("Stabilisering", "⌁") {
            RecordingStabilizer.showSettings(this@MainActivity)
        }

        val quickControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        quickControls.addView(lensButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
        quickControls.addView(cameraModeButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
        quickControls.addView(qualityButton, LinearLayout.LayoutParams(0, dp(42), 1f))

        val actionScroller = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, dp(4), 0)
        }
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(challengesButton, studioButton, profilesButton, shareButton, liveButton, stabilizationButton)
            .forEach { actionRow.addView(it, LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(8) }) }
        actionScroller.addView(actionRow)

        val bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(14))
            background = rounded(Color.parseColor("#F0111319"), dp(24).toFloat(), Color.parseColor("#33FFFFFF"), dp(1))
            elevation = dp(8).toFloat()
        }
        bottomPanel.addView(challengesText)
        bottomPanel.addView(quickControls, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        bottomPanel.addView(actionScroller, LinearLayout.LayoutParams(-1, dp(40)).apply { bottomMargin = dp(12) })
        bottomPanel.addView(recordButton, LinearLayout.LayoutParams(-1, dp(54)))
        root.addView(bottomPanel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = dp(18)
        })

        setContentView(root)
        updateHud(effectStudio.style)
        permissionLauncher.launch(arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ))
    }

    private fun setRecordingUi(active: Boolean) {
        recordButton.text = if (active) "STOPPA INSPELNING" else "STARTA INSPELNING"
        recordButton.background = rounded(
            Color.parseColor(if (active) "#8D2431" else "#D8323F"),
            dp(18).toFloat()
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Float, strokeColor: Int = Color.TRANSPARENT, strokeWidth: Int = 0): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
            if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
        }

    private fun styleUtilityButton(button: Button) {
        button.textSize = 10f
        button.letterSpacing = 0.02f
        button.setTextColor(Color.WHITE)
        button.setTypeface(button.typeface, Typeface.BOLD)
        button.setPadding(dp(6), 0, dp(6), 0)
        button.stateListAnimator = null
        button.background = rounded(Color.parseColor("#D91C1F27"), dp(13).toFloat(), Color.parseColor("#303F424B"), dp(1))
    }

    private fun actionChip(label: String, icon: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = "$icon  $label"
            textSize = 11f
            letterSpacing = 0.01f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#ECECF0"))
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded(Color.parseColor("#24272F"), dp(18).toFloat())
            setOnClickListener { action() }
        }

    /** Live UI decoration only. Exported MP4 is not composited in v5. */
    private fun updateHud(style: EffectStyle) {
        if (!::speedText.isInitialized || !::effectTint.isInitialized) return
        val tint = when (style.filter) {
            "Cinematic" -> 0x263E7997
            "Svartvitt" -> 0x55777777 // tint preview, not true grayscale
            "Neon Night" -> 0x443A12B8
            "Retro VHS" -> 0x448A6735
            "Varm" -> 0x33FF8800
            "Kall" -> 0x3355BBFF
            else -> Color.TRANSPARENT
        }
        effectTint.setBackgroundColor(tint)
        frameText.text = when (style.frame) {
            "Racing" -> "▌ RACING CAM ▐"
            "Neon" -> "✦ NEON RIDER ✦"
            "Retro" -> "● REC  VHS"
            "Minimal" -> "GPS CAM"
            else -> ""
        }
        frameText.setBackgroundColor(when (style.frame) {
            "Racing" -> 0xBB8B0000.toInt()
            "Neon" -> 0xBB4B0082.toInt()
            "Retro" -> 0xAA3D342A.toInt()
            else -> Color.TRANSPARENT
        })
        stickerText.text = when (style.sticker) {
            "REC" -> "● REC"
            "Stjärnor" -> "★ ★"
            "Blixt" -> "⚡"
            "Trofé" -> "🏆"
            else -> ""
        }
        speedText.visibility = if (style.speedometer == "Dold") View.GONE else View.VISIBLE
        speedText.text = when (style.speedometer) {
            "Analog" -> String.format(Locale.getDefault(), "◉ %.0f km/h", currentKmh)
            "Båda" -> String.format(Locale.getDefault(), "◉  %.0f km/h", currentKmh)
            else -> String.format(Locale.getDefault(), "%.0f km/h", currentKmh)
        }
        speedText.setTypeface(null, Typeface.BOLD)
    }

    private fun makeVideoCapture(cameraInfo: androidx.camera.core.CameraInfo): Pair<Preview, VideoCapture<Recorder>> {
        val camera2Info = Camera2CameraInfo.from(cameraInfo)
        val videoModes = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
        ) ?: intArrayOf()
        val opticalModes = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
        ) ?: intArrayOf()
        val previewBuilder = Preview.Builder()
        val selectedQuality = if (videoPrefs().getString("recording_quality", "fhd") == "hd") Quality.HD else Quality.FHD
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(selectedQuality, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
            .build()
        val videoBuilder = VideoCapture.Builder(recorder)
        val previewInterop = Camera2Interop.Extender(previewBuilder)
        val videoInterop = Camera2Interop.Extender(videoBuilder)
        if (videoModes.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)) {
            previewInterop.setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            videoInterop.setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        }
        if (opticalModes.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)) {
            previewInterop.setCaptureRequestOption(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            videoInterop.setCaptureRequestOption(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        }
        return previewBuilder.build() to videoBuilder.build()
    }

    private fun discoverCameraLenses(): List<CameraLens> {
        val manager = getSystemService(CAMERA_SERVICE) as CameraManager
        val candidates = mutableListOf<CameraLens>()
        val seen = mutableSetOf<Pair<Int, String>>()

        for (id in manager.cameraIdList) {
            val characteristics = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facing = when (characteristics.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> CameraSelector.LENS_FACING_BACK
                CameraCharacteristics.LENS_FACING_FRONT -> CameraSelector.LENS_FACING_FRONT
                else -> continue
            }
            val physicalIds = characteristics.physicalCameraIds
            if (physicalIds.isNotEmpty()) {
                physicalIds.forEach { physicalId ->
                    if (!seen.add(facing to physicalId)) return@forEach
                    val physical = runCatching { manager.getCameraCharacteristics(physicalId) }.getOrNull()
                    val focal = physical?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.maxOrNull() ?: 0f
                    val sensorWidth = physical?.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: 0f
                    val equivalent = if (sensorWidth > 0f) focal * 36f / sensorWidth else focal
                    candidates += CameraLens(physicalId, id, facing, true, "", equivalent)
                }
            } else if (seen.add(facing to id)) {
                val focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.maxOrNull() ?: 0f
                val sensorWidth = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: 0f
                val equivalent = if (sensorWidth > 0f) focal * 36f / sensorWidth else focal
                candidates += CameraLens(id, id, facing, false, "", equivalent)
            }
        }

        return candidates.groupBy { it.facing }.flatMap { (facing, group) ->
            val sorted = group.sortedWith(compareBy<CameraLens> { it.focalEquivalentMm }.thenBy { it.cameraId })
            sorted.mapIndexed { index, lens ->
                val label = if (facing == CameraSelector.LENS_FACING_FRONT) {
                    if (sorted.size > 1) "Framkamera ${index + 1}" else "Framkamera"
                } else {
                    when {
                        lens.focalEquivalentMm > 0f && lens.focalEquivalentMm < 22f -> "Ultravidvinkel"
                        lens.focalEquivalentMm >= 45f -> "Tele"
                        sorted.size > 1 -> "Huvudkamera"
                        else -> "Bakre kamera"
                    }.let { name ->
                        if (lens.focalEquivalentMm > 0f) "$name · ${lens.focalEquivalentMm.toInt()} mm ekv." else name
                    }
                }
                lens.copy(label = label)
            }
        }
    }

    private fun selectorFor(lens: CameraLens): CameraSelector {
        val builder = CameraSelector.Builder().requireLensFacing(lens.facing)
        if (lens.physical) {
            builder.addCameraFilter { infos ->
                infos.filter { Camera2CameraInfo.from(it).cameraId == lens.logicalCameraId }
            }.setPhysicalCameraId(lens.cameraId)
        } else {
            builder.addCameraFilter { infos ->
                infos.filter { Camera2CameraInfo.from(it).cameraId == lens.cameraId }
            }
        }
        return builder.build()
    }

    private fun showCameraLensPicker() {
        if (recording != null) {
            Toast.makeText(this, "Stoppa inspelningen innan du byter kamera", Toast.LENGTH_SHORT).show()
            return
        }
        if (cameraLenses.isEmpty()) {
            Toast.makeText(this, "Telefonens kameror har inte lästs in ännu", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = cameraLenses.indexOfFirst {
            it.cameraId == selectedCameraId && it.facing == selectedLensFacing && it.physical == selectedLensPhysical
        }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Välj kamera eller lins")
            .setSingleChoiceItems(cameraLenses.map { it.label }.toTypedArray(), selected) { dialog, index ->
                val lens = cameraLenses[index]
                selectedCameraId = lens.cameraId
                selectedLensFacing = lens.facing
                selectedLensPhysical = lens.physical
                getSharedPreferences("speedcam_camera", MODE_PRIVATE).edit()
                    .putString("camera_id", lens.cameraId)
                    .putInt("lens_facing", lens.facing)
                    .putBoolean("is_physical", lens.physical)
                    .apply()
                lensButton.text = "LINS"
                dialog.dismiss()
                bindCamera()
            }
            .setNegativeButton("Stäng", null)
            .show()
    }

    private fun videoPrefs() = getSharedPreferences("video_settings", MODE_PRIVATE)

    private fun qualityButtonLabel(): String =
        if (videoPrefs().getString("recording_quality", "fhd") == "hd") "720p" else "1080p"

    private fun showVideoQualitySettings() {
        val isHd = videoPrefs().getString("recording_quality", "fhd") == "hd"
        val choices = arrayOf("720p – mindre filer", "1080p – standard")
        AlertDialog.Builder(this)
            .setTitle("Videokvalitet och filstorlek")
            .setSingleChoiceItems(choices, if (isHd) 0 else 1) { dialog, selected ->
                videoPrefs().edit().putString("recording_quality", if (selected == 0) "hd" else "fhd").apply()
                qualityButton.text = qualityButtonLabel()
                dialog.dismiss()
                if (recording == null) bindCamera()
                Toast.makeText(this, if (selected == 0) "720p valt – mindre videofiler" else "1080p valt – standardkvalitet", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Stäng", null)
            .show()
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                if (recording != null) return@addListener
                provider.unbindAll()
                cameraLenses = discoverCameraLenses()
                if (cameraLenses.isEmpty()) throw IllegalStateException("Telefonen visar inga tillgängliga kameror")
                val prefs = getSharedPreferences("speedcam_camera", MODE_PRIVATE)
                val savedId = prefs.getString("camera_id", null)
                val savedFacing = prefs.getInt("lens_facing", CameraSelector.LENS_FACING_BACK)
                val savedPhysical = prefs.getBoolean("is_physical", false)
                val selected = cameraLenses.firstOrNull {
                    it.cameraId == savedId && it.facing == savedFacing && it.physical == savedPhysical
                } ?: cameraLenses.firstOrNull {
                    it.facing == CameraSelector.LENS_FACING_BACK && it.label.startsWith("Huvudkamera")
                } ?: cameraLenses.firstOrNull { it.facing == CameraSelector.LENS_FACING_BACK } ?: cameraLenses.first()
                selectedCameraId = selected.cameraId
                selectedLensFacing = selected.facing
                selectedLensPhysical = selected.physical
                lensButton.text = "Kamera: ${selected.label}"
                val selectedSelector = selectorFor(selected)
                val selectedInfo = provider.availableCameraInfos.firstOrNull {
                    selectedSelector.filter(listOf(it)).isNotEmpty()
                } ?: throw IllegalStateException("${selected.label} saknas i CameraX")
                val (mainPreview, mainVideo) = makeVideoCapture(selectedInfo)
                mainPreview.surfaceProvider = previewView.surfaceProvider
                videoCapture = mainVideo
                frontCapture = null
                selfiePreview.visibility = android.view.View.GONE
                val selectedIsBack = selected.facing == CameraSelector.LENS_FACING_BACK
                concurrentSupported = selectedIsBack && provider.availableConcurrentCameraInfos.any { cameraList ->
                    cameraList.any { selectedSelector.filter(listOf(it)).isNotEmpty() } &&
                        cameraList.any { CameraSelector.DEFAULT_FRONT_CAMERA.filter(listOf(it)).isNotEmpty() }
                }
                if (selectedIsBack && dualEnabled && concurrentSupported) {
                    try {
                        val frontInfo = provider.availableCameraInfos.first {
                            CameraSelector.DEFAULT_FRONT_CAMERA.filter(listOf(it)).isNotEmpty()
                        }
                        val (frontPreview, frontVideo) = makeVideoCapture(frontInfo)
                        frontPreview.surfaceProvider = selfiePreview.surfaceProvider
                        val rearConfig = ConcurrentCamera.SingleCameraConfig(
                            selectedSelector,
                            UseCaseGroup.Builder().addUseCase(mainPreview).addUseCase(mainVideo).build(),
                            this
                        )
                        val frontConfig = ConcurrentCamera.SingleCameraConfig(
                            CameraSelector.DEFAULT_FRONT_CAMERA,
                            UseCaseGroup.Builder().addUseCase(frontPreview).addUseCase(frontVideo).build(),
                            this
                        )
                        provider.bindToLifecycle(listOf(rearConfig, frontConfig))
                        frontCapture = frontVideo
                        selfiePreview.visibility = android.view.View.VISIBLE
                        statusText.text = "Dubbelkamera redo • GPS • kamerastabilisering av"
                    } catch (dualError: Exception) {
                        provider.unbindAll()
                        provider.bindToLifecycle(this, selectedSelector, mainPreview, mainVideo)
                        statusText.text = "${selected.label} • enkelkamera • kamerastabilisering av"
                    }
                } else {
                    provider.bindToLifecycle(this, selectedSelector, mainPreview, mainVideo)
                    statusText.text = if (selectedIsBack && dualEnabled) {
                        "${selected.label} • dubbelkamera stöds inte • kamerastabilisering av"
                    } else {
                        "${selected.label} • kamerastabilisering av"
                    }
                }
                cameraModeButton.text = if (frontCapture != null) "DUBBEL PÅ" else "DUBBEL AV"
            } catch (e: Exception) { statusText.text = "Kamerafel: ${e.message}" }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).setMinUpdateIntervalMillis(500L).build()
        locationClient.requestLocationUpdates(request, callback, mainLooper)
    }

    private fun startRecording() {
        val capture = videoCapture ?: return
        val stabilization = RecordingStabilizer.get(this)
        val values = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, "SpeedCam_${System.currentTimeMillis()}.mp4"); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4"); put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SpeedCamGPS") }
        val options = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(values).build()
        var pending = capture.output.prepareRecording(this, options)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) pending = pending.withAudioEnabled()
        locationSamples.clear()
        distanceMeters = 0.0
        lastPoint = null
        recordingDual = frontCapture != null
        challengeEngine.startSession()
        challengesText.text = challengeEngine.activeDescription()
        locationSamples.add("elapsed_ms,utc_ms,latitude,longitude,speed_kmh,accuracy_m")
        startElapsed = SystemClock.elapsedRealtime()
        // Separate front MP4 is used instead of falsely claiming a composited picture-in-picture MP4.
        frontCapture?.let { front ->
            val frontValues = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "SpeedCam_SELFIE_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SpeedCamGPS")
            }
            val frontOptions = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                .setContentValues(frontValues).build()
            try {
                frontRecording = front.output.prepareRecording(this, frontOptions)
                    .start(ContextCompat.getMainExecutor(this)) { frontEvent ->
                        if (frontEvent is VideoRecordEvent.Finalize) {
                            frontRecording = null
                            if (frontEvent.hasError()) statusText.text = "Selfievideo misslyckades: ${frontEvent.error}"
                            else stabilizer.enqueue(frontEvent.outputResults.outputUri, stabilization) { _, message -> if (!isDestroyed) Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
                        }
                    }
            } catch (e: Exception) { statusText.text = "Selfie kunde inte startas: ${e.message}" }
        }
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> { setRecordingUi(true); statusText.text = "REC • mikrofon aktiv • musik kan fortsätta" }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    setRecordingUi(false)
                    if (!event.hasError()) lastVideoUri = event.outputResults.outputUri
                    statusText.text = if (event.hasError()) "Inspelningsfel: ${event.error}" else "Video sparad i Movies/SpeedCamGPS"
                    if (!event.hasError()) {
                        saveTelemetry()
                        stabilizer.enqueue(event.outputResults.outputUri, stabilization) { uri, message -> if (!isDestroyed) { if (uri != null && lastVideoUri == event.outputResults.outputUri) lastVideoUri = uri; Toast.makeText(this, message, Toast.LENGTH_LONG).show() } }
                        val seconds = ((SystemClock.elapsedRealtime() - startElapsed) / 1000L).coerceAtLeast(0)
                        val report = challengeEngine.finishSession(distanceMeters, seconds, recordingDual)
                        challengesText.text = report
                        AlertDialog.Builder(this).setTitle("Tur avslutad • XP")
                            .setMessage("Sträcka: %.2f km\nTid: %d min\n\n%s".format(Locale.getDefault(), distanceMeters / 1000.0, seconds / 60, report))
                            .setPositiveButton("OK", null).show()
                    }
                }
            }
        }
    }
    /** Uses Android Sharesheet: the receiving social app controls whether it accepts/uploads the file. */
    private fun shareLatestVideo() {
        val uri = lastVideoUri
        if (uri == null) {
            Toast.makeText(this, "Spela in och spara en video först", Toast.LENGTH_LONG).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Dela video till…"))
    }

    /** Stores destination configuration only. RTMP encoding and transport are NOT implemented yet. */
    private fun showLiveSettings() {
        val prefs = getSharedPreferences("live_settings", MODE_PRIVATE)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 12, 36, 8) }
        val platform = android.widget.Spinner(this)
        val platforms = arrayOf("Facebook", "TikTok", "Instagram", "Annan RTMPS")
        platform.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, platforms)
        platform.setSelection(platforms.indexOf(prefs.getString("platform", "Facebook")).coerceAtLeast(0))
        val url = EditText(this).apply { hint = "RTMPS-serveradress"; setSingleLine(true); setText(prefs.getString("url", "")) }
        val key = EditText(this).apply {
            hint = "Streamnyckel (anges vid sändning)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        layout.addView(TextView(this).apply { text = "Plattform (kräver egen åtkomst till live-streamnyckel)" })
        layout.addView(platform)
        layout.addView(url)
        layout.addView(key)
        layout.addView(TextView(this).apply { text = "OBS: Här sparas bara serveradressen och plattformen. Live-sändning är inte implementerad. Streamnyckeln sparas inte." })
        AlertDialog.Builder(this).setTitle("Livestreaming – förberedelser")
            .setView(layout)
            .setNegativeButton("Avbryt", null)
            .setPositiveButton("Spara inställningar") { _, _ ->
                prefs.edit().putString("platform", platforms[platform.selectedItemPosition])
                    .putString("url", url.text.toString().trim()).apply()
                key.text.clear()
                Toast.makeText(this, "Inställningar sparade. Livesändning kommer i senare version.", Toast.LENGTH_LONG).show()
            }.show()
    }

    private fun showChallenges() {
        AlertDialog.Builder(this).setTitle("Utmaningar & XP")
            .setMessage("Totalt: ${challengeEngine.totalXp()} XP\n\n${challengeEngine.activeDescription()}\n\nMål kontrolleras efter avslutad inspelning. Inga hastighetsutmaningar.")
            .setPositiveButton("OK", null).show()
    }

    private fun stopRecording() { recording?.stop(); frontRecording?.stop() }
    private fun saveTelemetry() {
        // GPS sidecar CSV; not burned into video in this MVP.
        try {
            val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, "SpeedCam_GPS_${System.currentTimeMillis()}.csv"); put(MediaStore.Downloads.MIME_TYPE, "text/csv"); put(MediaStore.Downloads.RELATIVE_PATH, "Download/SpeedCamGPS") }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(locationSamples.joinToString("\n")) }
        } catch (e: Exception) { statusText.text = "Video sparad; GPS-logg kunde inte sparas" }
    }
    override fun onDestroy() { recording?.stop(); frontRecording?.stop(); locationClient.removeLocationUpdates(callback); super.onDestroy() }
}
