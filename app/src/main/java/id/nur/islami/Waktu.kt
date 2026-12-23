package id.nur.islami

import android.app.*
import android.content.*
import android.icu.util.IslamicCalendar
import android.media.*
import android.net.Uri
import android.os.*
import java.util.Calendar
import kotlin.math.*
import android.icu.util.Calendar as Icu

const val FLAG = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
val indo get() = java.util.Locale.getDefault().language.let { it == "in" || it == "id" }
fun t(id: String, en: String) = if (indo) id else en
val Context.pref: SharedPreferences get() = getSharedPreferences("s", 0)

/** Parameter Kemenag RI: Subuh 20°, Isya 18°, Ashar 1x bayangan, ihtiyat 2 menit */
object Jadwal {
    val NAMA get() = if (indo) arrayOf("Subuh", "Terbit", "Dzuhur", "Ashar", "Maghrib", "Isya")
        else arrayOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")
    private fun s(d: Double) = sin(Math.toRadians(d))
    private fun c(d: Double) = cos(Math.toRadians(d))

    fun hitung(hari: Calendar, lat: Double, lon: Double): LongArray {
        val k = (hari.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val awal = k.timeInMillis
        val tz = k.timeZone.getOffset(awal + 43200000L) / 3600000.0
        val d = (awal + 43200000L) / 86400000.0 - 10957.5
        val g = 357.529 + .98560028 * d
        val q = 280.459 + .98564736 * d
        val l = q + 1.915 * s(g) + .02 * s(2 * g)
        val e = 23.439 - .00000036 * d
        val ra = Math.toDegrees(atan2(c(e) * s(l), c(l))) / 15
        val dec = Math.toDegrees(asin(s(e) * s(l)))
        val eqt = ((q / 15 - ra) % 24 + 36) % 24 - 12
        val noon = 12 + tz - lon / 15 - eqt
        fun sudut(alt: Double) = Math.toDegrees(acos((s(alt) - s(lat) * s(dec)) / (c(lat) * c(dec)))) / 15
        val ashar = Math.toDegrees(atan(1 / (1 + tan(Math.toRadians(abs(lat - dec))))))
        val set = sudut(-.833)
        val h = doubleArrayOf(noon - sudut(-20.0), noon - set, noon, noon + sudut(ashar), noon + set, noon + sudut(-18.0))
        return LongArray(6) { awal + (ceil(h[it] * 60).toLong() + if (it == 1) -2 else 2) * 60000 }
    }
}

object Hijri {
    val BULAN = arrayOf("Muharram", "Safar", "Rabiul Awal", "Rabiul Akhir", "Jumadil Awal", "Jumadil Akhir",
        "Rajab", "Sya'ban", "Ramadhan", "Syawal", "Dzulqa'dah", "Dzulhijjah")

    fun kal(c: Context, ms: Long) = IslamicCalendar().apply {
        calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        timeInMillis = ms + c.pref.getInt("koreksi", 0) * 86400000L
    }

    fun tanggal(c: Context, ms: Long) = kal(c, ms).let {
        "${it.get(Icu.DAY_OF_MONTH)} ${BULAN[it.get(Icu.MONTH)]} ${it.get(Icu.YEAR)} H"
    }

    fun sunnah(c: Context, ms: Long): String? {
        val h = kal(c, ms)
        val b = h.get(Icu.MONTH)
        val t = h.get(Icu.DAY_OF_MONTH)
        val hari = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_WEEK)
        return when {
            b == 8 || (b == 9 && t == 1) || (b == 11 && t in 10..13) -> null
            b == 11 && t == 9 -> t("Puasa Arafah", "Arafah fast")
            b == 0 && t == 9 -> t("Puasa Tasu'a", "Tasu'a fast")
            b == 0 && t == 10 -> t("Puasa Asyura", "Ashura fast")
            t in 13..15 -> t("Puasa Ayyamul Bidh", "White days fast")
            hari == Calendar.MONDAY -> t("Puasa Senin", "Monday fast")
            hari == Calendar.THURSDAY -> t("Puasa Kamis", "Thursday fast")
            else -> null
        }
    }
}

class Alarm : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == "SHOLAT" && c.pref.getBoolean("on", true))
            c.startForegroundService(Intent(c, Adzan::class.java).putExtra("i", i.getIntExtra("i", 0)))
        if (i.action == "PUASA" && c.pref.getBoolean("puasa", true)) {
            val m = c.getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel("puasa", t("Pengingat puasa", "Fasting reminder"), NotificationManager.IMPORTANCE_DEFAULT))
            m.notify(3, Notification.Builder(c, "puasa").setSmallIcon(R.drawable.icon)
                .setContentTitle(t("Besok ", "Tomorrow: ") + i.getStringExtra("n")).setContentText(t("Jangan lupa niat dan sahur.", "Remember your intention and suhoor.")).setAutoCancel(true).build())
        }
        if (i.action == "INGAT") {
            val m = c.getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel("ingat", t("Pengingat sholat", "Prayer reminder"), NotificationManager.IMPORTANCE_HIGH))
            val n = Jadwal.NAMA[i.getIntExtra("i", 0)]
            val menit = i.getIntExtra("m", 0)
            m.notify(4, Notification.Builder(c, "ingat").setSmallIcon(R.drawable.icon)
                .setContentTitle(t("$menit menit lagi $n", "$n in $menit minutes"))
                .setContentText(t("Segera bersiap dan berwudhu.", "Get ready and make wudu.")).setAutoCancel(true).build())
        }
        jadwalkan(c)
    }

    companion object {
        fun jadwalkan(c: Context) {
            val am = c.getSystemService(AlarmManager::class.java)
            val now = System.currentTimeMillis()
            val tepat = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            // pengingat puasa pukul 20.00 malam sebelumnya
            val d = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
            for (x in 0 until 60) {
                val n = Hijri.sunnah(c, d.timeInMillis + 57600000L)
                if (n != null && d.timeInMillis > now + 1000) {
                    val pi = PendingIntent.getBroadcast(c, 3, Intent(c, Alarm::class.java).setAction("PUASA").putExtra("n", n), FLAG)
                    if (tepat) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, d.timeInMillis, pi)
                    else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, d.timeInMillis, pi)
                    break
                }
                d.add(Calendar.DATE, 1)
            }
            val p = c.pref
            if (!p.contains("lat") || !tepat) return
            val menit = p.getInt("menit", 10)
            val ingat = { i: Int -> Intent(c, Alarm::class.java).setAction("INGAT").putExtra("i", i).putExtra("m", menit) }
            am.cancel(PendingIntent.getBroadcast(c, 4, ingat(0), FLAG))
            val h = Calendar.getInstance()
            var ada = false
            repeat(2) {
                val w = Jadwal.hitung(h, p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble())
                for (i in 0 until 6) if (!ada && menit > 0 && i != 1 && w[i] - menit * 60000L > now + 1000) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, w[i] - menit * 60000L,
                        PendingIntent.getBroadcast(c, 4, ingat(i), FLAG))
                    ada = true
                }
                h.add(Calendar.DATE, 1)
            }
            val day = Calendar.getInstance()
            repeat(2) {
                val t = Jadwal.hitung(day, p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble())
                for (i in 0 until 6) if (i != 1 && t[i] > now + 1000) {
                    val pi = PendingIntent.getBroadcast(c, 1, Intent(c, Alarm::class.java).setAction("SHOLAT").putExtra("i", i), FLAG)
                    val buka = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), FLAG)
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(t[i], buka), pi)
                    return
                }
                day.add(Calendar.DATE, 1)
            }
        }
    }
}

class Adzan : Service() {
    private var mp: MediaPlayer? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(input: Intent?, flags: Int, id: Int): Int {
        if (input == null || input.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        val i = input.getIntExtra("i", 0)
        val ch = NotificationChannel("adzan", "Adzan", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        val stop = PendingIntent.getService(this, 2, Intent(this, Adzan::class.java).setAction("STOP"), FLAG)
        startForeground(1, Notification.Builder(this, "adzan").setSmallIcon(R.drawable.icon)
            .setContentTitle(t("Waktu ${Jadwal.NAMA[i]} telah tiba", "It is time for ${Jadwal.NAMA[i]}")).setContentText(t("Mari tunaikan sholat.", "Time to pray."))
            .setDeleteIntent(stop).addAction(Notification.Action.Builder(null, t("Hentikan", "Stop"), stop).build()).build())
        mp?.release()
        // res/raw/adzan_subuh atau adzan; jika tidak ada, pakai nada alarm bawaan
        var r = if (i == 0) resources.getIdentifier("adzan_subuh", "raw", packageName) else 0
        if (r == 0) r = resources.getIdentifier("adzan", "raw", packageName)
        val uri = if (r != 0) Uri.parse("android.resource://$packageName/$r")
                  else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        try {
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setWakeMode(this@Adzan, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@Adzan, uri)
                setOnCompletionListener { stopForeground(STOP_FOREGROUND_DETACH); stopSelf() }
                prepare(); start()
            }
            if (r == 0) Handler(mainLooper).postDelayed({ stopSelf() }, 30000)
        } catch (e: Exception) { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() { mp?.release() }
}
