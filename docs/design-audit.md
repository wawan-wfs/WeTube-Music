# Audit desain WeTube Music (24 Desember 2026)

Alat: skill di `.claude/skills/` (unslop-anything, ui-ux-pro-max, apple-design, antislop). Aplikasi dijalankan di Linux dalam layar virtual, situs di `site/` dibuka dengan Chromium pada lebar 1280 dan 375.

## Sudah diperbaiki

| Temuan | Perbaikan |
| --- | --- |
| Nama "WeTube Music" terpotong di sidebar aplikasi | Ukuran huruf menyesuaikan lebar sidebar, nama dan "by WFS Project" sejajar dengan ikon |
| Gambar di situs masih menampilkan nama lama (halaman jam, beranda, galeri tema) | Halaman jam dipotret ulang dari WeTube Music, sidebar lama dipotong dari gambar beranda, gambar galeri dihapus dan diberi keterangan bahwa galeri dikelola Aeri |
| Angka ukuran dan memori di situs terbaca seperti hasil ukur WeTube Music | Diberi keterangan bahwa angkanya diukur proyek Aeri; klaim "14 MB" di bagian atas halaman dan deskripsi dihapus |
| Tautan di footer setinggi 22 px, di bawah target minimum 24 px | Dinaikkan ke 24 px |
| `transition: all` pada tab tema | Diganti dengan properti yang memang berubah |
| `cd wetube-music` di README tidak cocok dengan nama folder hasil `git clone` | Menjadi `cd WeTube-Music` |

Hasil cek lain: tidak ada gulir horizontal di 375 px, semua gambar punya teks alternatif, sudah ada gaya fokus keyboard dan `prefers-reduced-motion`.

## Sengaja tidak diubah

unslop-anything masih menandai glow berwarna, teks gradien, titik status, label huruf besar berjarak, dan kartu yang membesar saat disorot di situs. Itu bagian dari gaya visual yang diwarisi dari Aeri, dan antislop meminta persetujuan pemilik sebelum identitas visual diubah. Dua temuan gradien lain adalah efek lirik karaoke dan gambar sampul demo, jadi memang disengaja. Saran palet dan font dari ui-ux-pro-max tidak dipakai karena akan mengganti identitas WeTube.

## Belum dicek

- Tampilan di Windows dan macOS.
- Halaman yang butuh data dari YouTube Music (beranda, pencarian, pemutaran), karena mesin uji tidak bisa mengakses music.youtube.com.
- Sisa gambar tema di `site/img/` adalah tangkapan layar dari Aeri dengan tampilan yang sama.
