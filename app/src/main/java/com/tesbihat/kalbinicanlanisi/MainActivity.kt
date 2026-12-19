
package com.tesbihat.kalbinicanlanisi

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import android.content.Context

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("kalbin_zikri", Context.MODE_PRIVATE)
    }

    private var total = 0
    private lateinit var countView: TextView
    private lateinit var heartView: TextView
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        total = prefs.getInt("total", 0)
        buildUI()
        refresh()
    }

    private fun buildUI() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 30, 24, 30)
            setBackgroundColor(Color.rgb(24, 31, 36))
        }

        fun text(value: String, size: Float): TextView {
            return TextView(this).apply {
                text = value
                textSize = size
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding(8, 12, 8, 12)
            }
        }

        root.addView(text("KALBİN CANLANIŞI", 27f))

        root.addView(text(
            "Zikirle huzur bul, kalbini güzelleştir.", 16f
        ))

        heartView = text("♡", 100f).apply {
            setTextColor(Color.rgb(170, 130, 150))
        }
        root.addView(heartView)

        statusView = text("Kalbin huzur bulsun.", 17f)
        root.addView(statusView)

        root.addView(text("ZİKİR SAYACIN", 19f))

        countView = text("0", 42f)
        root.addView(countView)

        val names = listOf(
            "Estağfirullah",
            "Allahü Ekber",
            "Allahümme Salli",
            "Sübhanallah",
            "Elhamdülillah"
        )

        names.forEach { name ->
            val button = Button(this).apply {
                text = name
                textSize = 16f
                setOnClickListener {
                    total++
                    prefs.edit().putInt("total", total).apply()
                    refresh()
                }
            }
            root.addView(button)
        }

        val settingsButton = Button(this).apply {
            text = "⚙ ZİKİR AYARLARI"
            setOnClickListener { showSettings() }
        }
        root.addView(settingsButton)

        val resetButton = Button(this).apply {
            text = "Sayacı Sıfırla"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Sayacı sıfırla")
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
        root.addView(resetButton)

        setContentView(ScrollView(this).apply {
            addView(root)
        })
    }

    private fun refresh() {
        countView.text = total.toString()

        if (total == 0) {
            heartView.text = "♡"
            statusView.text = "Kalbin zikirle canlanmayı bekliyor."
        } else {
            heartView.text = "♥"
            heartView.setTextColor(Color.rgb(235, 105, 145))
            statusView.text = "Maşallah! Kalbin zikirle güzelleşiyor."
        }

        if (total >= 100) {
            statusView.text = "♥ Kalbin zikirle canlanıyor! ♥"
        }
    }

    private fun showSettings() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(30, 20, 30, 20)
        }

        val voiceSwitch = Switch(this).apply {
            text = "Sesli zikir"
            textSize = 17f
            isChecked = prefs.getBoolean("voice", false)
        }

        val vibrationSwitch = Switch(this).apply {
            text = "Titreşim"
            textSize = 17f
            isChecked = prefs.getBoolean("vibration", false)
        }

        val audioButton = Button(this).apply {
            text = "Zikir sesi seç / daha sonra ekle"
            setOnClickListener {
                Toast.makeText(
                    this@MainActivity,
                    "Ses dosyası ekleme özelliğini sonraki aşamada bağlayacağız.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        layout.addView(voiceSwitch)
        layout.addView(vibrationSwitch)
        layout.addView(audioButton)

        voiceSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("voice", checked).apply()
        }

        vibrationSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("vibration", checked).apply()
        }

        AlertDialog.Builder(this)
            .setTitle("Zikir Ayarları")
            .setView(layout)
            .setPositiveButton("Tamam", null)
            .show()
    }
}
