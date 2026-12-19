package com.tesbihat.kalbincanlanisi

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import android.os.*
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : Activity(), RecognitionListener {

    private val prefs by lazy {
        getSharedPreferences("kalbin_zikri_v2", Context.MODE_PRIVATE)
    }

    private var total = 0
    private var target = 1000
    private var selectedZikir = "ALLAHU EKBER"
    private var zikirList = mutableListOf<String>()

    private var voiceEnabled = true
    private var soundFeedbackEnabled = true
    private var vibrationEnabled = true
    private var customAudioUri: String? = null

    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var mediaPlayer: MediaPlayer? = null
    private var toneGen: ToneGenerator? = null

    private lateinit var heartView: LivingHeartView
    private lateinit var statusView: TextView
    private lateinit var micStatusView: TextView
    private lateinit var countView: TextView
    private lateinit var targetView: TextView
    private lateinit var zikirContainer: LinearLayout
    private lateinit var voiceToggleBtn: Button

    private var lastCountedTime = 0L
    private var lastPartialMatchCount = 0
    private var lastRecognizedZikir = ""

    companion object {
        private const val REQ_RECORD_AUDIO = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        loadState()
        buildUI()
        refresh()

        if (voiceEnabled) {
            checkMicPermissionAndInit()
        }
    }

    private fun loadState() {
        total = prefs.getInt("total", 0)
        target = prefs.getInt("target", 1000).coerceAtLeast(1)
        voiceEnabled = prefs.getBoolean("voice_enabled", true)
        soundFeedbackEnabled = prefs.getBoolean("sound_feedback", true)
        vibrationEnabled = prefs.getBoolean("vibration", true)
        customAudioUri = prefs.getString("custom_audio_uri", null)

        val savedJson = prefs.getString("zikir_list", null)
        if (savedJson != null) {
            val arr = JSONArray(savedJson)
            zikirList.clear()
            for (i in 0 until arr.length()) {
                zikirList.add(arr.getString(i))
            }
        }

        if (zikirList.isEmpty()) {
            zikirList.addAll(
                listOf(
                    "ALLAHU EKBER",
                    "ALLAHU KEBİR",
                    "LA İLAHE İLLALLAH",
                    "ELHAMDÜLİLLAH",
                    "SÜBHANALLAH",
                    "ESTAĞFİRULLAH"
                )
            )
            saveZikirList()
        }

        selectedZikir = prefs.getString("selected_zikir", zikirList.first()) ?: zikirList.first()
    }

    private fun saveZikirList() {
        val arr = JSONArray()
        zikirList.forEach { arr.put(it) }
        prefs.edit().putString("zikir_list", arr.toString()).apply()
    }

    private fun buildUI() {
        val topInset = getStatusBarHeight() + 24

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, topInset, 40, 48)
            setBackgroundColor(Color.rgb(16, 22, 28))
        }

        fun makeText(value: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView {
            return TextView(this).apply {
                text = value
                textSize = size
                gravity = Gravity.CENTER
                setTextColor(color)
                if (bold) setTypeface(null, Typeface.BOLD)
                setPadding(0, 8, 0, 8)
            }
        }

        root.addView(makeText("TESBİHATLARIM", 14f, Color.rgb(140, 185, 200), true))
        root.addView(makeText("KALBİN CANLANIŞI", 23f, Color.WHITE, true))
        root.addView(makeText("Zikirle huzur bul, kalbini dirilt.", 14f, Color.rgb(180, 195, 205)))

        heartView = LivingHeartView(this).apply {
            layoutParams = LinearLayout.LayoutParams(520, 480).apply {
                topMargin = 16
                bottomMargin = 8
            }
            setOnClickListener { incrementZikir() }
        }
        root.addView(heartView)

        statusView = makeText("Kalbin zikirle canlanmayı bekliyor.", 15f, Color.rgb(225, 210, 215))
        root.addView(statusView)

        micStatusView = makeText("Mikrofon hazırlanıyor...", 13f, Color.rgb(180, 210, 170))
        root.addView(micStatusView)

        countView = makeText("0", 48f, Color.WHITE, true)
        root.addView(countView)

        targetView = makeText("Hedef: 1000", 14f, Color.rgb(165, 195, 210))
        root.addView(targetView)

        voiceToggleBtn = Button(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setOnClickListener {
                voiceEnabled = !voiceEnabled
                prefs.edit().putBoolean("voice_enabled", voiceEnabled).apply()
                updateVoiceToggleButton()
                if (voiceEnabled) checkMicPermissionAndInit()
                else {
                    stopListening()
                    micStatusView.text = "Sesli zikir tanıma kapalı."
                }
            }
        }
        updateVoiceToggleButton()
        root.addView(voiceToggleBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 16; bottomMargin = 16 })

        root.addView(makeText("ZİKİR LİSTESİ (Söyle veya Dokun)", 13f, Color.rgb(155, 175, 190), true))

        zikirContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(zikirContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        rebuildZikirButtons()

        val addZikirBtn = Button(this).apply {
            text = "+ YENİ ZİKİR EKLE"
            textSize = 14f
            setBackgroundColor(Color.rgb(38, 60, 80))
            setTextColor(Color.WHITE)
            setOnClickListener { showAddZikirDialog() }
        }
        root.addView(addZikirBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 20 })

        val settingsButton = Button(this).apply {
            text = "⚙ AYARLAR (Hedef, Ses, Titreşim)"
            textSize = 14f
            setBackgroundColor(Color.rgb(45, 55, 68))
            setTextColor(Color.WHITE)
            setOnClickListener { showSettings() }
        }
        root.addView(settingsButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 12 })

        val resetButton = Button(this).apply {
            text = "Sayacı Sıfırla"
            textSize = 13f
            setBackgroundColor(Color.rgb(75, 35, 40))
            setTextColor(Color.rgb(245, 210, 210))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Sayacı Sıfırla")
                    .setMessage("Bütün zikir sayısı sıfırlansın mı?")
                    .setNegativeButton("Vazgeç", null)
                    .setPositiveButton("Sıfırla") { _, _ ->
                        total = 0
                        prefs.edit().putInt("total", 0).apply()
                        refresh()
                    }
                    .show()
            }
        }
        root.addView(resetButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 12 })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(16, 22, 28))
            addView(root)
        })
    }

    private fun getStatusBarHeight(): Int {
        val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) resources.getDimensionPixelSize(resourceId) else 64
    }

    private fun updateVoiceToggleButton() {
        if (voiceEnabled) {
            voiceToggleBtn.text = "🎙 SESLİ ZİKİR TANIMA: AÇIK"
            voiceToggleBtn.setBackgroundColor(Color.rgb(32, 110, 75))
        } else {
            voiceToggleBtn.text = "🔇 SESLİ ZİKİR TANIMA: KAPALI"
            voiceToggleBtn.setBackgroundColor(Color.rgb(85, 50, 50))
        }
    }

    private fun rebuildZikirButtons() {
        zikirContainer.removeAllViews()
        zikirList.forEach { zikir ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val isSelected = zikir.equals(selectedZikir, ignoreCase = true)
            val btn = Button(this).apply {
                text = if (isSelected) "● $zikir" else zikir
                textSize = 14f
                setTextColor(Color.WHITE)
                setBackgroundColor(
                    if (isSelected) Color.rgb(140, 35, 50) else Color.rgb(28, 38, 48)
                )
                setOnClickListener {
                    selectedZikir = zikir
                    prefs.edit().putString("selected_zikir", selectedZikir).apply()
                    rebuildZikirButtons()
                    incrementZikir()
                }
            }

            row.addView(btn, LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { topMargin = 8; rightMargin = 8 })

            if (zikirList.size > 1) {
                val delBtn = Button(this).apply {
                    text = "✕"
                    textSize = 13f
                    setTextColor(Color.rgb(230, 150, 150))
                    setBackgroundColor(Color.rgb(45, 30, 35))
                    setOnClickListener {
                        zikirList.remove(zikir)
                        saveZikirList()
                        if (selectedZikir.equals(zikir, ignoreCase = true)) {
                            selectedZikir = zikirList.first()
                            prefs.edit().putString("selected_zikir", selectedZikir).apply()
                        }
                        rebuildZikirButtons()
                        refresh()
                    }
                }
                row.addView(delBtn, LinearLayout.LayoutParams(
                    110,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 8 })
            }

            zikirContainer.addView(row)
        }
    }

    private fun incrementZikir() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCountedTime < 350L) return
        lastCountedTime = now

        total++
        prefs.edit().putInt("total", total).apply()
        heartView.beat()
        playFeedback()
        refresh()
    }

    private fun playFeedback() {
        if (vibrationEnabled) {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(45)
            }
        }
        if (soundFeedbackEnabled) {
            try {
                if (!customAudioUri.isNullOrEmpty()) {
                    mediaPlayer?.release()
                    mediaPlayer = MediaPlayer.create(this, Uri.parse(customAudioUri))
                    mediaPlayer?.start()
                } else {
                    toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
                }
            } catch (_: Exception) {
                toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
            }
        }
    }

    private fun refresh() {
        countView.text = total.toString()
        val progress = (total.toFloat() / target.toFloat()).coerceIn(0f, 1f)
        heartView.setVitality(progress)

        val pct = (progress * 100).toInt()
        targetView.text = "Aktif Zikir: $selectedZikir  •  Hedef: $target (%$pct)"

        statusView.text = when {
            total == 0 -> "Kalbin zikirle canlanmayı bekliyor."
            progress < 0.25f -> "Kalbin ilk nurla kıpırdamaya başladı..."
            progress < 0.50f -> "Zikir ritmiyle kalbin güçleniyor."
            progress < 0.75f -> "Kalbin nurla doluyor, devam et."
            progress < 1.0f -> "Hedefe çok yaklaştın, kalbin parlıyor!"
            else -> "Elhamdülillah! Hedef tamamlandı, kalbin dipdiri."
        }
    }

    private fun showAddZikirDialog() {
        val input = EditText(this).apply {
            hint = "Örn: LA HAVLE VE LA KUVVETE"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        }
        AlertDialog.Builder(this)
            .setTitle("Yeni Zikir Ekle")
            .setView(input)
            .setNegativeButton("İptal", null)
            .setPositiveButton("Ekle") { _, _ ->
                val text = input.text.toString().trim().uppercase(Locale("tr", "TR"))
                if (text.isNotEmpty() && zikirList.none { it.equals(text, ignoreCase = true) }) {
                    zikirList.add(text)
                    selectedZikir = text
                    saveZikirList()
                    prefs.edit().putString("selected_zikir", selectedZikir).apply()
                    rebuildZikirButtons()
                    refresh()
                }
            }
            .show()
    }

    private fun showSettings() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val targetInput = EditText(this).apply {
            hint = "Hedef Zikir Sayısı"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(target.toString())
        }
        layout.addView(TextView(this).apply { text = "Hedef Zikir Sayısı:" })
        layout.addView(targetInput)

        val soundCheck = CheckBox(this).apply {
            text = "Sesli Geri Bildirim"
            isChecked = soundFeedbackEnabled
        }
        layout.addView(soundCheck)

        val vibCheck = CheckBox(this).apply {
            text = "Titreşim Geri Bildirimi"
            isChecked = vibrationEnabled
        }
        layout.addView(vibCheck)

        AlertDialog.Builder(this)
            .setTitle("Ayarlar")
            .setView(layout)
            .setNegativeButton("İptal", null)
            .setPositiveButton("Kaydet") { _, _ ->
                target = targetInput.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1000
                soundFeedbackEnabled = soundCheck.isChecked
                vibrationEnabled = vibCheck.isChecked
                prefs.edit()
                    .putInt("target", target)
                    .putBoolean("sound_feedback", soundFeedbackEnabled)
                    .putBoolean("vibration", vibrationEnabled)
                    .apply()
                refresh()
            }
            .show()
    }

    private fun checkMicPermissionAndInit() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO)
            return
        }
        initVoskModel()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO && grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            initVoskModel()
        } else {
            micStatusView.text = "Mikrofon izni verilmedi. Kalbe dokunarak zikredebilirsiniz."
        }
    }

    private fun initVoskModel() {
        if (model != null) {
            startListening()
            return
        }
        micStatusView.text = "Türkçe ses modeli yükleniyor..."
        StorageService.unpack(
            this,
            "model-tr",
            "model",
            { loadedModel ->
                model = loadedModel
                startListening()
            },
            { exception ->
                micStatusView.text = "Ses modeli yüklenemedi: ${exception.message}"
            }
        )
    }

    private fun startListening() {
        val currentModel = model ?: return
        try {
            stopListening()
            val rec = Recognizer(currentModel, 16000.0f)
            speechService = SpeechService(rec, 16000.0f)
            speechService?.startListening(this)
            micStatusView.text = "Dinleniyor: '$selectedZikir' söyleyebilirsiniz..."
        } catch (e: IOException) {
            micStatusView.text = "Mikrofon başlatılamadı: ${e.message}"
        }
    }

    private fun stopListening() {
        speechService?.stop()
        speechService?.shutdown()
        speechService = null
    }

    private fun normalizeText(raw: String): String {
        return raw.lowercase(Locale("tr", "TR"))
            .replace("â", "a")
            .replace("î", "i")
            .replace("û", "u")
            .replace(Regex("[^a-zçğıöşü0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun processSpokenText(text: String, isFinal: Boolean) {
        val spoken = normalizeText(text)
        if (spoken.isEmpty()) return

        for (zikir in zikirList) {
            val targetNorm = normalizeText(zikir)
            if (targetNorm.isEmpty()) continue

            val occurrences = spoken.windowed(targetNorm.length, 1).count { it == targetNorm }
            if (occurrences > 0) {
                if (!selectedZikir.equals(zikir, ignoreCase = true)) {
                    selectedZikir = zikir
                    prefs.edit().putString("selected_zikir", selectedZikir).apply()
                    rebuildZikirButtons()
                }
                if (isFinal) {
                    val remaining = (occurrences - lastPartialMatchCount).coerceAtLeast(0)
                    repeat(remaining) { incrementZikir() }
                    lastPartialMatchCount = 0
                    lastRecognizedZikir = ""
                } else {
                    if (lastRecognizedZikir != targetNorm) {
                        lastPartialMatchCount = 0
                        lastRecognizedZikir = targetNorm
                    }
                    if (occurrences > lastPartialMatchCount) {
                        val diff = occurrences - lastPartialMatchCount
                        lastPartialMatchCount = occurrences
                        repeat(diff) { incrementZikir() }
                    }
                }
                return
            }
        }

        if (isFinal) {
            lastPartialMatchCount = 0
            lastRecognizedZikir = ""
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        if (hypothesis.isNullOrEmpty()) return
        try {
            val partial = JSONObject(hypothesis).optString("partial", "")
            processSpokenText(partial, isFinal = false)
        } catch (_: Exception) {
        }
    }

    override fun onResult(hypothesis: String?) {
        if (hypothesis.isNullOrEmpty()) return
        try {
            val text = JSONObject(hypothesis).optString("text", "")
            processSpokenText(text, isFinal = true)
        } catch (_: Exception) {
        }
    }

    override fun onFinalResult(hypothesis: String?) {
        onResult(hypothesis)
    }

    override fun onError(exception: Exception?) {
        micStatusView.text = "Ses algılama hatası: ${exception?.message ?: "Bilinmeyen hata"}"
    }

    override fun onTimeout() {
        if (voiceEnabled) startListening()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopListening()
        mediaPlayer?.release()
        toneGen?.release()
    }
}

class LivingHeartView(context: Context) : View(context) {

    private var vitality = 0f
    private var pulseScale = 1f

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val veinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
    }
    private val heartPath = Path()

    fun setVitality(value: Float) {
        vitality = value.coerceIn(0f, 1f)
        invalidate()
    }

    fun beat() {
        ValueAnimator.ofFloat(1f, 1.18f, 0.96f, 1.06f, 1f).apply {
            duration = 420L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                pulseScale = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val baseSize = (minOf(width, height) * 0.42f) * pulseScale

        val r = (95 + (145 * vitality)).toInt().coerceIn(0, 255)
        val g = (35 - (15 * vitality)).toInt().coerceIn(0, 255)
        val b = (45 - (15 * vitality)).toInt().coerceIn(0, 255)

        glowPaint.color = Color.argb((40 + (110 * vitality)).toInt(), 255, 65, 85)
        canvas.drawCircle(cx, cy, baseSize * (1.05f + 0.25f * vitality), glowPaint)

        heartPath.reset()
        val topY = cy - baseSize * 0.35f
        val bottomY = cy + baseSize * 0.85f
        heartPath.moveTo(cx, topY)
        heartPath.cubicTo(
            cx - baseSize * 1.1f, cy - baseSize * 1.1f,
            cx - baseSize * 1.4f, cy + baseSize * 0.25f,
            cx, bottomY
        )
        heartPath.cubicTo(
            cx + baseSize * 1.4f, cy + baseSize * 0.25f,
            cx + baseSize * 1.1f, cy - baseSize * 1.1f,
            cx, topY
        )
        heartPath.close()

        heartPaint.color = Color.rgb(r, g, b)
        canvas.drawPath(heartPath, heartPaint)

        veinPaint.color = Color.argb((80 + (175 * vitality)).toInt(), 255, 215, 110)
        for (i in 0 until 6) {
            val angle = Math.toRadians((i * 60.0) - 30.0)
            val endX = cx + (cos(angle) * baseSize * 0.55f).toFloat()
            val endY = cy + (sin(angle) * baseSize * 0.55f).toFloat()
            canvas.drawLine(cx, cy, endX, endY, veinPaint)
        }
    }
}
