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
