package com.tesbihat.kalbinicanlanisi

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.widget.*
import android.graphics.Color
import android.view.Gravity
import androidx.appcompat.app.AppCompatActivity
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import org.vosk.android.SpeechStreamService
import org.vosk.android.StorageService
import org.vosk.android.RecognitionListener
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity(), RecognitionListener {
    private var model: Model? = null
    private var speech: SpeechService? = null
    private var total = 0
    private lateinit var countView: TextView
    private lateinit var statusView: TextView
    private lateinit var heartView: TextView
    private lateinit var startButton: Button
    private val prefs by lazy { getSharedPreferences("dhikr", MODE_PRIVATE) }
    private val tone by lazy { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75) }
    private val phrases = listOf("estağfirullah", "allahu ekber", "allahu kebir", "subhanallah", "elhamdülillah")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        total = prefs.getInt("total", 0).coerceIn(0,1000)
        buildUi()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 10)
        statusView.text = "Türkçe çevrimdışı ses modeli hazırlanıyor…"
        StorageService.unpack(this, "model", "model", { m ->
            model = m
            statusView.text = "Hazır. Mikrofonu başlatabilirsin."
        }, { e -> statusView.text = "Ses modeli yüklenemedi: ${e.message}" })
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_HORIZONTAL; setPadding(24,28,24,24); setBackgroundColor(Color.rgb(255,248,241)) }
        fun label(text:String,size:Float,bold:Boolean=false)=TextView(this).apply { this.text=text; textSize=size; setTextColor(Color.rgb(65,43,35)); gravity=Gravity.CENTER; if(bold) setTypeface(null,1); setPadding(4,10,4,10) }
        root.addView(label("KALBİN CANLANIŞI",14,true))
        root.addView(label("1000 TESBİHAT",25,true))
        heartView=label("♥",150,true).apply { setTextColor(Color.rgb(177,139,101)) }
        root.addView(heartView)
        countView=label("0 / 1000",34,true); root.addView(countView)
        statusView=label("Başlatmak için hazır",14); root.addView(statusView)
        startButton=Button(this).apply { text="Mikrofonu başlat"; setOnClickListener { toggleListening() } }
        root.addView(startButton)
        val names=listOf("Estağfirullah","Allahu Ekber","Allahu Kebir","Subhanallah","Elhamdülillah")
        names.forEach { name -> root.addView(Button(this).apply { text=name; isAllCaps=false; setOnClickListener { increment(name) } }) }
        root.addView(Button(this).apply { text="Sayacı sıfırla"; setOnClickListener { total=0; prefs.edit().putInt("total",0).apply(); refresh() } })
        root.addView(label("Ses tanıma cihaz üzerinde Vosk Türkçe modeliyle yapılır. İlk model uygulamaya gömülüdür; internet gerekmez.",12))
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun toggleListening() {
        if (speech != null) { speech?.stop(); speech=null; startButton.text="Mikrofonu başlat"; statusView.text="Dinleme durduruldu"; return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10); return
        }
        val m=model ?: run { statusView.text="Ses modeli henüz hazır değil."; return }
        try {
            speech=SpeechService(Recognizer(m,16000.0f),16000.0f)
            speech?.startListening(this)
            startButton.text="Dinlemeyi durdur"
            statusView.text="Dinliyorum… Bir zikri söyle ve kısa durakla."
        } catch (e: Exception) { statusView.text="Mikrofon başlatılamadı: ${e.message}"; speech=null }
    }

    private fun increment(name:String) {
        if(total>=1000)return
        total++; prefs.edit().putInt("total",total).apply()
        statusView.text="Algılandı: $name"
        tone.startTone(ToneGenerator.TONE_PROP_BEEP,110)
        refresh()
        if(total>=1000){ speech?.stop(); speech=null; startButton.text="Hedef tamamlandı"; statusView.text="1000 tesbihat tamamlandı. Allah kabul etsin." }
    }

    private fun handle(text:String) {
        val normalized=text.lowercase(Locale("tr","TR"))
        val matched=phrases.firstOrNull { normalized.contains(it) } ?: return
        val now=System.currentTimeMillis()
        if(now-lastAccepted<1400)return
        lastAccepted=now
        runOnUiThread { increment(matched.replaceFirstChar { it.uppercase(Locale("tr","TR")) }) }
    }
    private var lastAccepted=0L
    override fun onResult(hypothesis:String?) { parse(hypothesis) }
    override fun onFinalResult(hypothesis:String?) { parse(hypothesis) }
    override fun onPartialResult(hypothesis:String?) {}
    private fun parse(raw:String?) { if(raw.isNullOrBlank())return; try { handle(JSONObject(raw).optString("text","")) } catch (_:Exception) {} }
    override fun onError(exception:Exception?) { runOnUiThread { statusView.text="Ses tanıma hatası: ${exception?.message}" } }
    override fun onTimeout() { runOnUiThread { statusView.text="Dinleme zaman aşımına uğradı. Yeniden başlat." ; speech=null; startButton.text="Mikrofonu başlat" } }
    private fun refresh() {
        countView.text="$total / 1000"
        val f=total/1000f
        heartView.setTextColor(Color.rgb((177+(214-177)*f).toInt(),(139+(35-139)*f).toInt(),(101+(65-101)*f).toInt()))
        heartView.textSize=150f+f*15
    }
    override fun onDestroy() { speech?.stop(); model?.close(); tone.release(); super.onDestroy() }
}
