# Changelog

## 1.1.0 — 2026-12-18

### 🇮🇩 Bahasa Indonesia

**Lirik lagu di layar mobil**
- Baris lirik lagu yang sedang diputar (Spotify atau pemutar lain) tampil di atas Android Auto dan berjalan mengikuti lagu. Lirik diambil dari lrclib.net.
- Tembus sentuh: tombol Android Auto di belakang lirik tetap bisa ditekan.
- Bisa diatur: posisi (atas/bawah), ukuran teks, gaya (pil, pita, atau teks saja), baris berikutnya, dan lebih redup saat malam. Perubahan tampilan langsung terlihat tanpa sambung ulang.
- Pilihan apakah lirik langsung tampil di awal setiap perjalanan.
- Mode karaoke saat parkir: lirik besar memenuhi layar, lalu otomatis tertutup begitu mobil jalan.
- Butuh akses notifikasi. Statusnya terlihat di Settings → Lirik lagu.

**Perjalanan**
- Speedometer dari GPS di pojok layar mobil, dengan pilihan posisi dan warna merah di atas batas kecepatan.
- Lebih keras saat ngebut: volume musik naik sedikit di kecepatan tinggi dan turun lagi saat pelan.
- Pengingat istirahat setelah 1–3 jam menyetir, lewat suara atau notifikasi.
- Ingat lokasi parkir: notifikasi saat mobil terputus, langsung bisa dibuka di peta.
- Lanjutkan musik otomatis saat tersambung ke mobil.

**Perintah suara baru** (memakai wake word masing-masing)
- "tampilkan lirik" / "sembunyikan lirik": hanya untuk perjalanan ini.
- "selalu tampilkan lirik" / "selalu sembunyikan lirik": mengubah setelan.
- "mode karaoke" / "keluar karaoke"
- "lagu apa ini?": menyebutkan judul dan penyanyi.

**Lebih cepat dan ringan**
- Google Assistant terbuka lebih cepat saat wake word diucapkan bersama kalimat. Penulisan suara (TTS) dan pembukaan Assistant sekarang berjalan bersamaan.
- Membuka mic Assistant tidak lagi menahan video Android Auto.
- Pengolahan suara dipindah dari thread utama, sehingga layar mobil tetap mulus.
- Fitur baru dirancang hemat: tanpa polling, GPS memakai yang sudah menyala, dan lirik dicari sekali per lagu.

**Lainnya**
- Halo Awan sekarang sepenuhnya rilis maspinguin: pengecekan update mengambil dari rilis Halo Awan sendiri, dan halaman About menampilkan "Dibuat oleh maspinguin · Berbasis AA Bridge 1.3.0".
- Ajakan donasi dan tautan pembayaran dari aplikasi asal dihapus. Dukungan untuk maspinguin sekarang lewat Saweria, dari halaman About.

Semua fitur baru punya setelan on/off sendiri di Settings.

---

### 🇬🇧 English

**Song lyrics on the car screen**
- The current line of the song playing (Spotify or any other player) shows over Android Auto and follows the song. Lyrics come from lrclib.net.
- Touch passes through: Android Auto buttons under the lyrics still work.
- Adjustable: position (top/bottom), text size, style (pill, band or text only), next line, and dimmer at night. Changes show at once, no reconnect.
- Choose whether lyrics show when a drive starts.
- Karaoke while parked: large full-screen lyrics that close by themselves as soon as the car moves.
- Needs Notification access. Its status shows in Settings → Song lyrics.

**Drive**
- GPS speedometer in a corner of the car screen, with a choice of corner and a red warning above a set speed.
- Louder at speed: the music goes up a little at high speed and back down when slower.
- Rest reminder after 1–3 hours of driving, spoken or as a notification.
- Remember where I parked: a notification when the car disconnects that opens the spot in maps.
- Resume music automatically when the car connects.

**New voice commands** (with your own wake word)
- "show lyrics" / "hide lyrics": for this drive only.
- "always show lyrics" / "always hide lyrics": changes the setting.
- "karaoke mode" / "exit karaoke"
- "what song is this?": says the title and artist.

**Faster and lighter**
- Google Assistant opens sooner when the wake word comes with a sentence. Speech synthesis (TTS) and opening Assistant now happen at the same time.
- Opening the Assistant mic no longer holds up Android Auto video.
- Voice processing moved off the main thread, so the car screen stays smooth.
- The new features are built to be light: no polling, GPS reuses what's already on, and lyrics are looked up once per song.

**Other**
- Halo Awan is now fully maspinguin's release: update checks use Halo Awan's own releases, and About shows "Made by maspinguin · Based on AA Bridge 1.3.0".
- The donation prompts and payment links from the original app are removed. Support for maspinguin now goes through Saweria, from the About page.

Every new feature has its own on/off switch in Settings.
