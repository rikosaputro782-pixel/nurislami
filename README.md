# Nurislami

Aplikasi Android pendamping ibadah harian, ditulis dengan Kotlin.

## Fitur
- Jadwal sholat berdasarkan lokasi (parameter Kemenag RI) dengan hitung mundur
- Alarm waktu sholat dan pengingat sebelum adzan
- Al-Qur'an 114 surah, Juz Amma, Yasin, pencarian surah, dan penanda bacaan
- Murottal per ayat (Alafasy) dengan opsi pengulangan
- Panduan sholat wajib dan sunnah, tahlil, dzikir, serta doa harian
- Kompas arah kiblat
- Kalender Hijriah dan pengingat puasa sunnah
- Bahasa Indonesia dan Inggris, mendukung mode gelap

## Persyaratan
Android 8.0 (API 26) ke atas. Internet diperlukan untuk memutar murottal.

## Build
```bash
gradle assembleDebug
```
Memakai JDK 17 dan Gradle 8.7. APK juga dibuat otomatis oleh GitHub Actions dan bisa diunduh dari bagian Artifacts.

## Kredit
- Teks dan terjemahan Al-Qur'an: [quran-json](https://github.com/risan/quran-json) (CC BY-SA 4.0)
- Audio murottal: [everyayah.com](https://everyayah.com)
- Font Arab: Amiri (SIL Open Font License)
