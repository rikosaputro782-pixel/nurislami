package id.nur.islami

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.*
import android.hardware.*
import android.location.*
import android.media.*
import android.os.*
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import org.json.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

data class Item(val judul: String, val arab: String, val arti: String, val key: String? = null, val max: Int = 0, var n: Int = 0)

val GOLD = 0xFFC9952F.toInt()
val TEAL = 0xFF0B4F4A.toInt()

class MainActivity : Activity(), LocationListener, SensorEventListener {
    private val stack = mutableListOf<Pair<String, () -> View>>()
    private val quran by lazy { JSONArray(baca("quran.json")) }
    private val data by lazy { JSONObject(baca("data.json")) }
    private val amiri by lazy { Typeface.createFromAsset(assets, "amiri.ttf") }
    private val tick = Handler(Looper.getMainLooper())
    private var detik: Runnable? = null
    private var mp: MediaPlayer? = null
    private var main = -1
    private var ulang = 1
    private var ke = 1
    private var list: ListView? = null
    private var items = listOf<Item>()
    private var kompas: Kompas? = null
    private val gelap get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val ink get() = if (gelap) Color.WHITE else 0xFF12302C.toInt()

    private fun baca(n: String) = assets.open(n).bufferedReader().use { it.readText() }

    override fun onCreate(b: Bundle?) {
        setTheme(if (gelap) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(b)
        window.statusBarColor = TEAL
        buka("Nurislami") { beranda() }
        val izin = mutableListOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION")
        if (Build.VERSION.SDK_INT >= 33) izin.add("android.permission.POST_NOTIFICATIONS")
        requestPermissions(izin.toTypedArray(), 1)
    }

    // ---------- navigasi & komponen ----------
    private fun buka(judul: String, v: () -> View) { stack.add(judul to v); tampil() }

    private fun tampil() {
        stopAudio(); matikanKompas()
        detik?.let { tick.removeCallbacks(it) }; detik = null
        list = null
        val (judul, v) = stack.last()
        setContentView(col(teks(judul, 22f, Color.WHITE).apply { setBackgroundColor(TEAL); setPadding(40, 36, 40, 36) }).apply {
            addView(v(), LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (stack.size > 1) { stack.removeAt(stack.lastIndex); tampil() } else finish()
    }

    private fun teks(s: String, size: Float = 16f, warna: Int = ink) = TextView(this).apply {
        text = s; textSize = size; setTextColor(warna); setPadding(24, 12, 24, 12)
    }
    private fun tombol(s: String, aksi: (Button) -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; setOnClickListener { aksi(this) }
    }
    private fun col(vararg v: View) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; v.forEach { addView(it) } }
    private fun baris(vararg v: View) = LinearLayout(this).apply { v.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) } }
    private fun gulir(v: View) = ScrollView(this).apply { addView(v.apply { setPadding(24, 24, 24, 48) }) }

    // ---------- beranda ----------
    private fun beranda(): View {
        val info = teks("", 16f)
        detik = object : Runnable {
            override fun run() { info.text = jadwalTeks(); tick.postDelayed(this, 1000) }
        }.also { it.run() }
        val root = col(info, baris(
            tombol("Adzan: " + status(pref.getBoolean("on", true))) {
                val on = !pref.getBoolean("on", true); pref.edit().putBoolean("on", on).apply()
                it.text = "Adzan: " + status(on)
            },
            tombol(t("Tes adzan", "Test adhan")) { startForegroundService(Intent(this, Adzan::class.java).putExtra("i", 2)) }))
        fun label(m: Int) = t("Pengingat sebelum adzan: ", "Reminder before adhan: ") + if (m == 0) status(false) else "$m " + t("menit", "min")
        root.addView(tombol(label(pref.getInt("menit", 10))) {
            val pilihan = listOf(0, 5, 10, 15, 20, 30)
            val m = pilihan[(pilihan.indexOf(pref.getInt("menit", 10)) + 1) % pilihan.size]
            pref.edit().putInt("menit", m).apply(); it.text = label(m); Alarm.jadwalkan(this)
        })
        pref.getString("last", null)?.split(":")?.map { it.toInt() }?.let { (s, v) ->
            root.addView(tombol(t("Lanjutkan: ${nama(s)} ayat $v", "Continue: ${nama(s)} verse $v")) { surah(s, v) })
        }
        val menu = listOf<Pair<String, () -> Unit>>(
            t("Sholat Wajib", "Obligatory Prayers") to { buka(t("Sholat Wajib", "Obligatory Prayers")) { bacaan(panduan()) } },
            t("Sholat Sunnah", "Sunnah Prayers") to { buka(t("Sholat Sunnah", "Sunnah Prayers")) { bacaan(doa("sunnah")) } },
            t("Al-Qur'an", "Qur'an") to { buka(t("Al-Qur'an", "Qur'an")) { daftar(1) } },
            t("Juz Amma", "Juz Amma") to { buka(t("Juz Amma", "Juz Amma")) { daftar(78) } },
            t("Surah Yasin", "Surah Yasin") to { surah(36) },
            t("Tahlil", "Tahlil") to { buka(t("Tahlil", "Tahlil")) { bacaan(tahlil()) } },
            t("Dzikir", "Dhikr") to { buka(t("Dzikir", "Dhikr")) { bacaan(doa("dzikir")) } },
            t("Doa Harian", "Daily Duas") to { buka(t("Doa Harian", "Daily Duas")) { bacaan(doa("doa")) } },
            t("Arah Kiblat", "Qibla") to { buka(t("Arah Kiblat", "Qibla")) { kiblat() } },
            t("Kalender Hijriah", "Hijri Calendar") to { buka(t("Kalender Hijriah", "Hijri Calendar")) { kalender() } })
        menu.chunked(2).forEach { p -> root.addView(baris(*p.map { (n, f) -> tombol(n) { f() }.apply { minHeight = 180 } }.toTypedArray())) }
        root.addView(teks(t("Teks dan terjemahan", "Text and translation") + ": quran-json (CC BY-SA 4.0)", 12f))
        return gulir(root)
    }

    private fun status(on: Boolean) = if (on) t("aktif", "on") else t("mati", "off")

    private fun jadwalTeks(): String {
        if (!pref.contains("lat")) return t("Aktifkan GPS dan izinkan akses lokasi untuk jadwal sholat.", "Enable GPS and allow location access for prayer times.")
        val t = Jadwal.hitung(Calendar.getInstance(), pref.getFloat("lat", 0f).toDouble(), pref.getFloat("lon", 0f).toDouble())
        val now = System.currentTimeMillis()
        val next = (0 until 6).firstOrNull { it != 1 && t[it] > now }
        val i = next ?: 0
        val s = (t[i] + (if (next == null) 86400000L else 0L) - now) / 1000
        val jam = SimpleDateFormat("HH:mm", Locale.US)
        return "${Hijri.tanggal(this, now)}\n${t("Menuju", "Next:")} ${Jadwal.NAMA[i]}: %02d:%02d:%02d\n\n".format(s / 3600, s / 60 % 60, s % 60) +
            (0 until 6).joinToString("\n") { "${Jadwal.NAMA[it]}  ${jam.format(Date(t[it]))}" }
    }

    // ---------- Al-Qur'an & bacaan ----------
    private fun nama(s: Int) = quran.getJSONObject(s - 1).getString("transliteration")

    private fun ayat(s: Int, a: Int = 1, b: Int = 999): List<Item> {
        val v = quran.getJSONObject(s - 1).getJSONArray("verses")
        return (a..minOf(b, v.length())).map {
            val x = v.getJSONObject(it - 1)
            Item("${nama(s)} : $it", x.getString("text"), x.getString(if (indo) "translation" else "en"), "$s:$it")
        }
    }

    private fun item(j: JSONArray) = Item(j.getString(if (indo) 0 else 4), j.getString(1), j.getString(if (indo) 2 else 5), max = j.optInt(3))
    private fun doa(k: String) = data.getJSONArray(k).let { a -> (0 until a.length()).map { item(a.getJSONArray(it)) } }
    // "§1" menyisipkan Al-Fatihah lengkap setelah keterangannya
    private fun panduan() = doa("wajib").flatMap {
        if (it.arab == "§1") listOf(it.copy(arab = "")) + ayat(1) else listOf(it)
    }

    private fun tahlil() = data.getJSONArray("tahlil").let { a ->
        (0 until a.length()).flatMap {
            val j = a.getJSONArray(it)
            if (j.length() == 3) ayat(j.getInt(0), j.getInt(1), j.getInt(2)) else listOf(item(j))
        }
    }

    private fun surah(s: Int, v: Int = 1) {
        val basmalah = if (s != 1 && s != 9) listOf(Item("", quran.getJSONObject(0).getJSONArray("verses").getJSONObject(0).getString("text"), "")) else emptyList()
        val isi = basmalah + ayat(s)
        buka(nama(s)) { bacaan(isi, if (v > 1) v - 1 + basmalah.size else 0) }
    }

    private fun daftar(dari: Int): View {
        var tampak = (dari..114).toList()
        fun label(s: Int) = quran.getJSONObject(s - 1).let {
            "$s. ${it.getString("transliteration")}  ${it.getString("name")}\n${it.getString(if (indo) "translation" else "en")}, ${it.getInt("total_verses")} ${t("ayat", "verses")}"
        }
        val ad = ArrayAdapter(this, android.R.layout.simple_list_item_1, tampak.map { label(it) }.toMutableList())
        val cari = EditText(this).apply { hint = t("Cari nama atau nomor surah", "Search surah name or number") }
        cari.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable) {
                tampak = (dari..114).filter { label(it).contains(e.toString(), true) }
                ad.clear(); ad.addAll(tampak.map { label(it) })
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        val lv = ListView(this).apply { adapter = ad; setOnItemClickListener { _, _, i, _ -> surah(tampak[i]) } }
        return col(cari).apply { addView(lv, LinearLayout.LayoutParams(-1, 0, 1f)) }
    }

    private fun bacaan(isi: List<Item>, mulai: Int = 0): View {
        items = isi
        val ad = object : BaseAdapter() {
            override fun getCount() = isi.size
            override fun getItem(i: Int) = isi[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, lama: View?, p: ViewGroup?): View {
                val x = isi[i]
                val fs = pref.getInt("fs", 28).toFloat()
                val box = col(teks(x.judul, 13f, GOLD), teks(x.arab, fs).apply { typeface = amiri; gravity = Gravity.END }, teks(x.arti))
                if (i == main) box.setBackgroundColor(0x33C9952F)
                x.key?.let { key -> box.addView(baris(
                    tombol(if (i == main) t("■ Berhenti", "■ Stop") else t("▶ Putar", "▶ Play")) { if (i == main) stopAudio() else putar(i) },
                    tombol(t("Tandai dibaca", "Bookmark")) { pref.edit().putString("last", key).apply(); it.text = t("Ditandai ✓", "Bookmarked ✓") })) }
                if (x.max > 0) box.addView(tombol("${x.n} / ${x.max}") { x.n = if (x.n >= x.max) 0 else x.n + 1; it.text = "${x.n} / ${x.max}" })
                return box
            }
        }
        val lv = ListView(this).apply { adapter = ad; itemsCanFocus = true; setSelection(mulai) }
        list = lv
        fun zoom(d: Int) { pref.edit().putInt("fs", (pref.getInt("fs", 28) + d).coerceIn(22, 44)).apply(); ad.notifyDataSetChanged() }
        val bar = baris(tombol("A−") { zoom(-3) }, tombol("A+") { zoom(3) })
        if (isi.any { it.key != null }) bar.addView(tombol(t("Ulang", "Repeat") + " ${ulang}x") {
            ulang = when (ulang) { 1 -> 3; 3 -> 5; else -> 1 }; it.text = "Ulang ${ulang}x"
        })
        return col(bar).apply { addView(lv, LinearLayout.LayoutParams(-1, 0, 1f)) }
    }

    // ---------- murottal per ayat (Alafasy, everyayah.com) ----------
    private fun segarkan() { (list?.adapter as? BaseAdapter)?.notifyDataSetChanged() }

    private fun stopAudio() {
        mp?.release(); mp = null; main = -1; segarkan()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun putar(i: Int) {
        stopAudio()
        val (s, v) = items[i].key!!.split(":").map { it.toInt() }
        main = i; ke = 1; segarkan(); list?.smoothScrollToPositionFromTop(i, 0)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        mp = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            setDataSource("https://everyayah.com/data/Alafasy_128kbps/%03d%03d.mp3".format(Locale.US, s, v))
            setOnPreparedListener { it.start() }
            setOnCompletionListener {
                if (ke < ulang) { ke++; it.start() }
                else {
                    val n = (i + 1 until items.size).firstOrNull { x -> items[x].key != null }
                    if (n != null) putar(n) else stopAudio()
                }
            }
            setOnErrorListener { _, _, _ ->
                Toast.makeText(this@MainActivity, t("Gagal memutar, cek internet", "Playback failed, check your internet"), Toast.LENGTH_SHORT).show()
                stopAudio(); true
            }
            prepareAsync()
        }
    }

    // ---------- kiblat ----------
    private fun kiblat(): View {
        if (!pref.contains("lat")) return teks(t("Lokasi belum tersedia. Aktifkan GPS lalu buka lagi halaman ini.", "Location unavailable. Turn on GPS and reopen this page."))
        val a = Math.toRadians(pref.getFloat("lat", 0f).toDouble())
        val d = Math.toRadians(39.826206 - pref.getFloat("lon", 0f))
        val m = Math.toRadians(21.422487)
        val qb = ((Math.toDegrees(atan2(sin(d), cos(a) * tan(m) - sin(a) * cos(d))) + 360) % 360).toFloat()
        val st = teks(t("Menunggu sensor kompas…", "Waiting for compass…"), 20f, GOLD)
        val k = Kompas(this, qb, ink, st)
        kompas = k
        val sm = getSystemService(SensorManager::class.java)
        val s = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (s != null) sm.registerListener(this, s, SensorManager.SENSOR_DELAY_UI) else st.text = t("HP ini tidak punya sensor kompas.", "This phone has no compass sensor.")
        return col(teks(t("Kiblat %.1f° dari utara", "Qibla %.1f° from north").format(qb)), st).apply {
            addView(k, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(teks(t("Letakkan HP mendatar, jauhkan dari logam. Jika meleset, gerakkan membentuk angka 8.", "Hold the phone flat, away from metal. If inaccurate, move it in a figure 8."), 13f))
        }
    }

    private fun matikanKompas() { getSystemService(SensorManager::class.java).unregisterListener(this); kompas = null }

    override fun onSensorChanged(e: SensorEvent) {
        val k = kompas ?: return
        val r = FloatArray(9); val o = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(r, e.values)
        SensorManager.getOrientation(r, o)
        val dek = GeomagneticField(pref.getFloat("lat", 0f), pref.getFloat("lon", 0f), 0f, System.currentTimeMillis()).declination
        k.arah((Math.toDegrees(o[0].toDouble()).toFloat() + dek + 360) % 360)
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    // ---------- kalender hijriah ----------
    private var geser = 0

    private fun kalender(): View {
        val root = col()
        fun gambar() {
            root.removeAllViews()
            val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 12); add(Calendar.MONTH, geser) }
            val id = if (indo) Locale("id", "ID") else Locale.ENGLISH
            val hari = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            val tahun = Calendar.getInstance().get(Calendar.YEAR)
            root.addView(teks("${t("Hari ini", "Today")}: ${Hijri.tanggal(this, System.currentTimeMillis())}", 18f, GOLD))
            root.addView(baris(tombol("‹") { geser--; gambar() }, teks(SimpleDateFormat("MMMM yyyy", id).format(c.time)), tombol("›") { geser++; gambar() }))
            val akhir = c.getActualMaximum(Calendar.DAY_OF_MONTH)
            root.addView(teks("${Hijri.tanggal(this, c.timeInMillis)} – ${Hijri.tanggal(this, c.timeInMillis + (akhir - 1) * 86400000L)}", 13f))
            val sel = mutableListOf<View>()
            t("Min,Sen,Sel,Rab,Kam,Jum,Sab", "Sun,Mon,Tue,Wed,Thu,Fri,Sat").split(",").forEach { sel.add(teks(it, 12f, GOLD).apply { gravity = Gravity.CENTER; setPadding(0, 8, 0, 8) }) }
            repeat(c.get(Calendar.DAY_OF_WEEK) - 1) { sel.add(View(this)) }
            val catatan = mutableListOf<String>()
            for (t in 1..akhir) {
                c.set(Calendar.DAY_OF_MONTH, t)
                val h = Hijri.kal(this, c.timeInMillis).get(android.icu.util.Calendar.DAY_OF_MONTH)
                val s = Hijri.sunnah(this, c.timeInMillis)
                if (s != null) catatan.add("$t: $s (${Hijri.tanggal(this, c.timeInMillis)})")
                sel.add(teks("$t\n$h" + if (s != null) " •" else "", 14f).apply {
                    gravity = Gravity.CENTER; setPadding(0, 10, 0, 10)
                    if (c.get(Calendar.DAY_OF_YEAR) == hari && c.get(Calendar.YEAR) == tahun) setBackgroundColor(0x55C9952F)
                })
            }
            while (sel.size % 7 != 0) sel.add(View(this))
            sel.chunked(7).forEach { root.addView(baris(*it.toTypedArray())) }
            val on = pref.getBoolean("puasa", true)
            val k = pref.getInt("koreksi", 0)
            fun atur(o: Boolean, n: Int) { pref.edit().putBoolean("puasa", o).putInt("koreksi", n.coerceIn(-2, 2)).apply(); Alarm.jadwalkan(this); gambar() }
            root.addView(baris(tombol(t("Pengingat puasa: ", "Fast reminder: ") + status(on)) { atur(!on, k) },
                tombol(t("−1 hari", "−1 day")) { atur(on, k - 1) }, tombol(t("+1 hari", "+1 day")) { atur(on, k + 1) }))
            root.addView(teks(t("Koreksi: $k hari. • = puasa sunnah", "Adjustment: $k days. • = sunnah fast") + "\n\n" + catatan.joinToString("\n"), 14f))
        }
        geser = 0; gambar()
        return gulir(root)
    }

    // ---------- lokasi ----------
    override fun onResume() { super.onResume(); lokasi(); if (stack.size == 1 || stack.last().first == t("Arah Kiblat", "Qibla")) tampil() }
    override fun onPause() {
        super.onPause(); stopAudio(); matikanKompas()
        detik?.let { tick.removeCallbacks(it) }
        getSystemService(LocationManager::class.java).removeUpdates(this)
    }
    override fun onRequestPermissionsResult(a: Int, b: Array<out String>, c: IntArray) { lokasi() }

    private fun lokasi() {
        val m = getSystemService(LocationManager::class.java)
        for (p in m.getProviders(true)) try {
            m.getLastKnownLocation(p)?.let { onLocationChanged(it) }
            m.requestLocationUpdates(p, 60000L, 500f, this)
        } catch (e: SecurityException) {}
        Alarm.jadwalkan(this)
    }
    override fun onLocationChanged(l: Location) {
        pref.edit().putFloat("lat", l.latitude.toFloat()).putFloat("lon", l.longitude.toFloat()).apply()
        Alarm.jadwalkan(this)
    }
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
}

class Kompas(c: Context, private val qb: Float, private val ink: Int, private val st: TextView) : View(c) {
    private var h = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun arah(x: Float) {
        h = x
        val s = (qb - h + 540) % 360 - 180
        st.text = if (abs(s) < 4) t("Sudah menghadap kiblat ✓", "Facing the qibla ✓") else t("Putar ke kanan", "Turn right").takeIf { s > 0 }.let { it ?: t("Putar ke kiri", "Turn left") } + " %.0f°".format(abs(s))
        invalidate()
    }

    override fun onDraw(g: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = min(x, y) * .8f
        p.color = GOLD; p.style = Paint.Style.STROKE; p.strokeWidth = 10f
        g.drawCircle(x, y, r, p)
        p.style = Paint.Style.FILL; p.textSize = r * .14f
        g.drawText("▼", x, y - r - 12, p)
        g.save(); g.rotate(-h, x, y)
        p.color = ink
        listOf("U", "T", "S", "B").forEach { g.drawText(it, x, y - r * .82f, p); g.rotate(90f, x, y) }
        g.rotate(qb, x, y)
        p.color = GOLD; p.strokeWidth = 14f
        g.drawLine(x, y, x, y - r * .5f, p)
        p.textSize = r * .22f
        g.drawText("🕋", x, y - r * .55f, p)
        g.restore()
    }
}
