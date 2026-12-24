# Penggajian

Panduan lengkap pengelolaan payroll, BPJS, dan PPh 21 karyawan.

## Setup Komponen Gaji

### Melihat Komponen Gaji

Buka menu **Penggajian** > **Komponen Gaji**.

![Daftar Komponen Gaji](screenshots/salary-components-list.png)

### Jenis Komponen

| Tipe | Contoh | Pengaruh ke Gaji |
|------|--------|------------------|
| **Pendapatan** | Gaji Pokok, Tunjangan | Menambah |
| **Potongan** | BPJS Karyawan, PPh 21 | Mengurangi |

### Menambah Komponen

1. Klik **Komponen Baru**

![Form Komponen Gaji](screenshots/salary-components-form.png)

2. Isi:
   - Nama komponen
   - Tipe (Pendapatan/Potongan)
   - Basis perhitungan (Fixed/Percentage)
   - Kena pajak (Ya/Tidak)
3. Klik **Simpan**

### Komponen Standar (dari Seed)

**Pendapatan:**
- Gaji Pokok
- Tunjangan Jabatan
- Tunjangan Kehadiran
- Tunjangan Makan
- Tunjangan Transport

**Potongan:**
- BPJS Kesehatan (Karyawan)
- BPJS Ketenagakerjaan JHT (Karyawan)
- BPJS Ketenagakerjaan JP (Karyawan)
- PPh 21

---

## Kelola Karyawan

### Melihat Daftar Karyawan

Buka menu **Penggajian** > **Karyawan**.

![Daftar Karyawan](screenshots/employees-list.png)

### Menambah Karyawan

1. Klik **Karyawan Baru**

![Form Karyawan](screenshots/employees-form.png)

2. Isi data:

**Data Pribadi:**
- NIK (Nomor Induk Karyawan)
- Nama lengkap
- Email, telepon, alamat

**Data Pajak:**
- NPWP
- Status PTKP

**Data Kepegawaian:**
- Jabatan, departemen
- Tanggal bergabung
- Tipe (Tetap/Kontrak)

**Data Bank:**
- Nama bank
- Nomor rekening

**Data BPJS:**
- No. BPJS Kesehatan
- No. BPJS Ketenagakerjaan

3. Klik **Simpan**

### Assign Komponen Gaji ke Karyawan

1. Buka detail karyawan, bagian **Komponen Gaji**
2. Pilih komponen jenis pendapatan, isi nominal per bulan dan tanggal mulai berlaku
3. Klik **Tambah**

Payroll menghitung gaji tiap karyawan dari bagian ini: jumlah semua komponen pendapatan yang berlaku pada hari terakhir periode. Jumlah itu menjadi dasar BPJS. Payroll ditolak jika ada karyawan aktif tanpa komponen pendapatan yang berlaku, dan pesannya menyebut nama karyawan tersebut.

Perubahan gaji dicatat dengan mengakhiri komponen lama lalu menambah yang baru:

1. Pada baris komponen lama, isi tanggal akhir dan klik **Akhiri**
2. Tambah komponen yang sama dengan nominal baru dan tanggal mulai sesudah tanggal akhir tadi

Contoh:

- Gaji Pokok Rp 5.000.000 (1 Jan 2025 – 30 Apr 2025)
- Gaji Pokok Rp 6.000.000 (1 Mei 2025 – seterusnya)

Komponen yang sama ditolak jika periodenya tumpang tindih dengan baris yang sudah ada. Komponen yang mulai berlaku di tengah bulan dihitung penuh untuk bulan itu.

---

## BPJS

### Tarif BPJS 2024

**BPJS Kesehatan:**

| Pihak | Tarif | Batas UMR |
|-------|-------|-----------|
| Perusahaan | 4% | Maks 12 juta |
| Karyawan | 1% | Maks 12 juta |

**BPJS Ketenagakerjaan:**

| Program | Perusahaan | Karyawan |
|---------|------------|----------|
| JHT | 3.7% | 2% |
| JKK | 0.24-1.74% | - |
| JKM | 0.3% | - |
| JP | 2% | 1% |

### Kalkulator BPJS

Buka menu **Penggajian** > **Kalkulator BPJS**.

![Kalkulator BPJS](screenshots/bpjs-calculator.png)

1. Masukkan gaji pokok
2. Sistem menghitung:
   - BPJS Kes (perusahaan + karyawan)
   - BPJS TK (JHT, JKK, JKM, JP)
   - Total beban perusahaan
   - Total potongan karyawan

---

## PPh 21 Karyawan

### Metode Perhitungan: TER (PMK 168/2023)

Aplikasi menggunakan metode **TER (Tarif Efektif Rata-rata)** sesuai PMK 168/2023, berlaku mulai Januari 2024.

**Januari–November:** PPh 21 bulanan = Gaji Bruto × Tarif TER

**Desember:** Rekonsiliasi tahunan — PPh 21 Desember = PPh 21 terutang setahun (tarif progresif PP 58/2023) dikurangi total PPh 21 Jan–Nov (TER).

#### Kategori TER

Status PTKP menentukan kategori TER:

| Kategori | Status PTKP |
|----------|-------------|
| **A** | TK/0, TK/1, K/0 |
| **B** | TK/2, TK/3, K/1, K/2 |
| **C** | K/3, K/I/0, K/I/1, K/I/2, K/I/3 |

Tarif TER ditentukan berdasarkan bracket penghasilan bruto bulanan dalam kategori tersebut (lihat PMK 168/2023 Lampiran A/B/C).

#### PPh 21 = 0 untuk Gaji Rendah

Untuk karyawan dengan gaji bruto di bawah batas bracket TER terendah, tarif TER = 0% sehingga PPh 21 = Rp 0. Ini umum terjadi di UMKM dengan gaji karyawan di bawah Rp 5.400.000/bulan (Kategori A) atau Rp 6.200.000/bulan (Kategori B).

Saat posting payroll dengan PPh 21 = 0, sistem otomatis melewatkan baris jurnal Hutang PPh 21 karena jurnal dengan nilai nol tidak bermakna. Jurnal yang dihasilkan hanya berisi baris dengan nilai > 0.

Kewajiban setor PPh 21 dan lapor SPT Masa PPh 21 tetap berlaku meskipun nilainya nihil.

#### Contoh Perhitungan

Karyawan dengan status K/2, gaji bruto Rp 11.253.000:
- Kategori TER: **B**
- Tarif TER: **2,50%**
- PPh 21 bulanan: Rp 11.253.000 × 2,50% = **Rp 281.325**

### Kalkulator PPh 21

Buka menu **Penggajian** > **Kalkulator PPh 21**.

![Kalkulator PPh 21](screenshots/pph21-calculator.png)

1. Masukkan:
   - Gaji bruto bulanan
   - Status PTKP
2. Sistem menghitung:
   - Kategori TER (A / B / C)
   - Tarif TER berdasarkan bracket penghasilan
   - PPh 21 bulanan (Bruto × Tarif TER)

### Referensi

- PMK 168/2023 — Tarif Efektif Rata-rata PPh 21
- PP 58/2023 — Rekonsiliasi tahunan (tarif progresif)
- PTKP per status (lihat [Perpajakan](04-perpajakan.md))

---

## Kapan Menggunakan Fitur Payroll?

### Gunakan Fitur Payroll Untuk:

✅ Gaji karyawan tetap/kontrak dengan kewajiban BPJS
✅ Perusahaan wajib potong PPh 21
✅ Butuh bukti potong 1721-A1 untuk karyawan
✅ Karyawan perlu akses slip gaji online
✅ Tracking komponen gaji detail (tunjangan, potongan)

### Gunakan Transaksi "Bayar Beban Gaji" Untuk:

✅ Bayar kontraktor lepas (tanpa BPJS/PPh 21)
✅ Bonus di luar payroll reguler
✅ Penarikan dana pemilik (bukan gaji karyawan)
✅ Pembayaran ad-hoc yang tidak perlu slip gaji

### Perbedaan Akuntansi

| Aspek | Fitur Payroll | Transaksi Simple |
|-------|---------------|------------------|
| **Jurnal** | 5 baris (pisah hutang) | 2 baris (langsung bayar) |
| **Beban** | Gaji bruto + BPJS perusahaan | Nominal transfer saja |
| **Kewajiban** | Hutang Gaji, BPJS, PPh 21 | Tidak ada hutang |
| **Kalkulasi** | Otomatis BPJS + PPh 21 | Manual |
| **Tax compliance** | Otomatis hitung & lapor | Tanggung jawab manual |
| **Slip gaji** | Generate otomatis | Tidak ada |
| **Bukti potong** | Generate 1721-A1 | Tidak ada |

### Contoh Jurnal: Payroll vs Simple

**Fitur Payroll** (otomatis):
```
Dr. Beban Gaji              30.000.000
Dr. Beban BPJS Perusahaan    3.432.000
    Cr. Hutang Gaji             26.250.000
    Cr. Hutang BPJS              6.432.000
    Cr. Hutang PPh 21              750.000
```

**Transaksi Simple**:
```
Dr. Beban Gaji              10.000.000
    Cr. Bank                    10.000.000
```

**Kesimpulan:** Gunakan fitur payroll untuk karyawan tetap. Gunakan transaksi simple hanya untuk pembayaran ad-hoc yang tidak perlu tracking BPJS/PPh 21.

---

## Proses Penggajian

### Melihat Daftar Payroll

Buka menu **Penggajian** > **Payroll**.

![Daftar Payroll](screenshots/payroll-list.png)

### Membuat Payroll Baru

1. Klik **Payroll Baru**

![Form Payroll](screenshots/payroll-form.png)

2. Isi:
   - Periode (bulan/tahun)
   - Tanggal pembayaran
3. Klik **Buat**
4. Sistem generate slip gaji untuk semua karyawan aktif

### Workflow Payroll

```
DRAFT → CALCULATED → APPROVED → POSTED
```

| Status | Aksi |
|--------|------|
| DRAFT | Edit komponen individual |
| CALCULATED | Review perhitungan |
| APPROVED | Siap diposting |
| POSTED | Jurnal gaji dibuat; pembayaran gaji bersih, BPJS, dan PPh 21 dicatat dari halaman payroll |

Siklus lengkap: hitung → setujui → posting → bayar. Pembayaran dijelaskan di [Pembayaran Kewajiban Payroll](#pembayaran-kewajiban-payroll).

### Melihat Detail Payroll

Klik payroll untuk melihat detail:

![Detail Payroll](screenshots/payroll-detail.png)

**Informasi per karyawan:**
- Gaji pokok
- Tunjangan (jabatan, kehadiran, makan, transport)
- Total pendapatan (bruto)
- BPJS Karyawan
- PPh 21
- Total potongan
- Gaji bersih (take home pay)

### Posting Payroll

1. Pastikan status APPROVED
2. Klik **Posting**
3. Sistem membuat jurnal:
   ```
   Dr. Beban Gaji              xxx
   Dr. Beban BPJS Perusahaan   xxx
       Cr. Hutang Gaji             xxx
       Cr. Hutang BPJS             xxx
       Cr. Hutang PPh 21           xxx  ← hanya jika PPh 21 > 0
   ```

**Catatan:** Baris jurnal dengan nilai nol otomatis dilewatkan. Untuk karyawan UMKM dengan gaji rendah (PPh 21 = 0), jurnal hanya berisi 4 baris tanpa Hutang PPh 21.

**Beban gaji sudah dibukukan di luar payroll.** Jika periode payroll sudah punya jurnal posted yang mendebit akun beban gaji (misalnya transfer gaji yang dicatat Dr. Beban Gaji / Cr. Bank), halaman payroll menampilkan daftar jurnal tersebut. Posting payroll di atasnya membebankan gaji dua kali. Untuk tetap posting, centang **Tetap posting**, lalu reklasifikasi jurnal tersebut (lihat [Reklasifikasi Gaji yang Dibukukan di Luar Payroll](#reklasifikasi-gaji-yang-dibukukan-di-luar-payroll)).

---

## Bonus, THR, dan Rekonsiliasi Gaji

### Mencatat Bonus dan THR

Bonus dan THR dicatat per karyawan pada payroll berstatus DRAFT atau CALCULATED.

1. Buka detail payroll, bagian **Bonus dan THR**.
2. Pilih karyawan dan jenis, isi jumlah dan keterangan, lalu klik **Tambah**.
3. Payroll berstatus CALCULATED langsung dihitung ulang dengan kelas JKK yang sama.

Dampak perhitungan:

- Tarif TER dicari dari total gaji, bonus, THR, dan natura bulan itu. Contoh kategori A: gaji 10.000.000 ditambah THR 5.000.000 menjadi 15.000.000 dengan tarif 6%, sehingga PPh 21 bulan itu 900.000.
- Rekonsiliasi Desember menghitung seluruh penghasilan setahun. Jika potongan Januari sampai November melebihi pajak setahun, PPh 21 Desember bernilai negatif dan kelebihannya menambah gaji bersih.
- BPJS dihitung dari jumlah komponen pendapatan karyawan, tanpa bonus dan THR.
- 1721-A1 menampilkan bonus dan THR pada baris **8c**. Penghasilan bruto adalah jumlah baris 8a, 8b, dan 8c.

Pembatasan:

- Baris tidak bisa diubah setelah payroll APPROVED. Matikan persetujuan otomatis pada jadwal payroll untuk bulan yang memuat bonus atau THR.
- Karyawan harus aktif. Perhitungan payroll gagal jika ada baris milik karyawan yang sudah tidak aktif. Hapus baris tersebut atau aktifkan kembali karyawannya.

### Jurnal Payroll

Baris jurnal yang bernilai nol dilewatkan, sehingga payroll tanpa bonus menghasilkan jurnal yang sama seperti sebelumnya.

| Posisi | Akun | Nilai |
|--------|------|-------|
| Debit | Beban Gaji | Gaji tanpa bonus dan THR |
| Debit | 5.8.01 Beban Bonus | Total bonus |
| Debit | 5.8.02 Beban THR | Total THR |
| Debit | Beban BPJS | BPJS perusahaan |
| Debit | Hutang PPh 21 | Kelebihan potong yang dikembalikan, jika total PPh 21 negatif |
| Kredit | Hutang Gaji | Gaji bersih |
| Kredit | Hutang BPJS | BPJS perusahaan dan karyawan |
| Kredit | Hutang PPh 21 | PPh 21, jika total positif |

Natura tidak masuk jurnal payroll karena bebannya sudah dicatat oleh transaksinya sendiri.

### Peringatan Jurnal Gaji

Akun gaji adalah akun pada baris debit template **Post Gaji Bulanan** dengan formula `grossSalary`, `bonus`, atau `thr`.

- Transaksi yang mendebit akun gaji pada bulan yang sudah memiliki payroll menampilkan peringatan di halaman detail transaksi. Posting dari daftar transaksi membuka halaman detail jika ada peringatan. Respons API memuat field `warnings`.
- Halaman detail payroll dan respons API payroll menampilkan peringatan untuk setiap transaksi di luar payroll yang mendebit akun gaji pada periode tersebut, termasuk draf.

Peringatan tidak menghalangi penyimpanan atau posting. Baris jurnal tidak menyimpan karyawan, sehingga pencocokan berdasarkan periode. Karyawan yang namanya atau NIK-nya tertulis pada keterangan transaksi disebut dalam peringatan.

Payroll yang dibatalkan, jurnal penutup, dan transaksi yang dibatalkan tidak memicu peringatan. Beban gaji pada akun di luar template, misalnya akun tenaga lepas tersendiri, tidak terdeteksi.

### Rekonsiliasi Gaji

Buka menu **Payroll** > **Rekonsiliasi Gaji** dan pilih tahun. Setiap bulan menampilkan isi payroll, beban di buku, dan selisihnya.

| Hasil | Arti |
|-------|------|
| Sesuai | Payroll sudah diposting dan beban di buku sama dengan bruto tunai payroll |
| Ada selisih | Payroll sudah diposting, tetapi beban di buku berbeda: ada jurnal gaji lain, atau jurnal payroll dibatalkan |
| Payroll belum diposting | Payroll ada tetapi belum masuk buku. Beban di buku pada baris ini berasal dari jurnal di luar payroll |
| Beban gaji tanpa payroll | Ada beban gaji tanpa payroll, sehingga PPh 21 dan 1721-A1 tidak mencakup penghasilan tersebut |
| Tidak ada aktivitas | Tidak ada payroll dan tidak ada beban gaji |

Transaksi di luar payroll tampil di bawah baris bulannya dengan tautan ke detail transaksi.

Peringatan **Payroll Belum Diposting** muncul jika payroll berstatus APPROVED belum diposting setelah melewati akhir periode ditambah ambang batas (hari). Lihat [Peringatan](15-peringatan.md).

---

## Pembayaran Kewajiban Payroll

Posting payroll mencatat tiga hutang: gaji bersih (Hutang Gaji), BPJS (Hutang BPJS), dan PPh 21 (Hutang PPh 21). Pembayarannya dicatat di halaman payroll yang sudah POSTED, bagian **Pembayaran Hutang Payroll**. Akun hutang diambil dari baris kredit template **Post Gaji Bulanan**.

### Saldo per Hutang

| Kolom | Isi |
|-------|-----|
| Terutang | Kredit jurnal payroll pada akun hutang |
| Dibayar | Pembayaran yang jurnalnya sudah diposting |
| Menunggu Posting | Pembayaran yang jurnalnya masih draft |
| Sisa | Terutang - Dibayar - Menunggu Posting |

Pembayaran yang melebihi sisa ditolak. Draft ikut dihitung, sehingga pembayaran yang sama tidak bisa dicatat dua kali. Pembayaran sebagian boleh.

### Mencatat Pembayaran

1. Buka payroll berstatus POSTED.
2. Di bagian **Pembayaran Hutang Payroll**, isi:
   - Hutang: Gaji bersih, BPJS, atau PPh 21
   - Tanggal bayar
   - Dibayar dari: akun kas/bank
   - Jumlah
   - Biaya transfer dan akun biaya, jika bank memotong biaya (isi 0 jika tidak ada)
3. Centang **Langsung posting** untuk memposting jurnalnya sekarang. Tanpa centang, jurnal dibuat sebagai draft dan diposting dari menu Transaksi.
4. Klik **Catat Pembayaran**.

Jurnal:
```
Dr. Hutang Gaji / Hutang BPJS / Hutang PPh 21   jumlah
Dr. Beban biaya transfer                        biaya
    Cr. Bank                                        jumlah + biaya
```

Draft pembayaran tidak bisa diubah dari menu Transaksi. Untuk mengoreksi, klik **Hapus** pada baris pembayaran lalu catat ulang. Pembayaran yang sudah diposting dikoreksi dengan membatalkan (void) transaksinya; jumlahnya kembali ke sisa.

Daftar payroll punya filter **Gaji bersih belum lunas** untuk menampilkan payroll POSTED yang gaji bersihnya belum lunas.

### Pembayaran dari Mutasi Bank

Di halaman rekonsiliasi bank, baris uang keluar yang belum cocok punya tautan **Payroll**. Pilih payroll, hutang, dan biaya transfer, lalu klik **Catat dan Cocokkan**. Jumlah pembayaran = uang keluar - biaya; tanggal dan akun bank mengikuti mutasi. Jurnalnya langsung dicocokkan dengan baris mutasi. Satu baris mutasi hanya bisa menjadi satu pembayaran. Menghapus draft pembayarannya mengembalikan baris mutasi ke status belum cocok.

### Reklasifikasi Gaji yang Dibukukan di Luar Payroll

Jika transfer gaji dicatat Dr. Beban Gaji / Cr. Bank padahal payroll periodenya sudah diposting, beban gaji tercatat dua kali dan Hutang Gaji tidak berkurang.

1. Buka **Payroll** > **Rekonsiliasi Gaji**. Jurnal di luar payroll tampil di bawah baris bulannya.
2. Klik **Reklasifikasi sebagai pembayaran payroll** pada jurnal yang sudah diposting.
3. Pilih payroll yang dibayar, hutang, akun beban, dan jumlah.
4. Klik **Reklasifikasi**.

Jurnal koreksi, bertanggal sama dengan jurnal sumber:
```
Dr. Hutang Gaji             jumlah
    Cr. Beban Gaji              jumlah
```

Jumlah dibatasi oleh sisa hutang payroll dan oleh debit jurnal sumber pada akun beban tersebut dikurangi reklasifikasi sebelumnya. Akun beban yang bisa dipilih adalah akun yang didebit jurnal sumber dan juga didebit template payroll.

### Timeline Kewajiban Payroll

| Tanggal | Aktivitas | Pencatatan | Deadline |
|---------|-----------|----------|----------|
| 25-31 | Posting payroll (jurnal dibuat) | Post Gaji Bulanan | Akhir bulan |
| 1-5 | Transfer gaji ke rekening karyawan | Pembayaran payroll: Gaji bersih | - |
| Maks 10 | Bayar BPJS ke institusi | Pembayaran payroll: BPJS | **Wajib** |
| Maks 10 | Setor PPh 21 ke kas negara | Pembayaran payroll: PPh 21 | **Wajib** |
| Maks 20 | Lapor SPT Masa PPh 21 | (Eksternal DJP) | **Wajib** |

---

## Layanan Mandiri Karyawan

### Fitur Self-Service

Menu **Layanan Mandiri** berisi Slip Gaji Saya, Bukti Potong PPh 21, dan Profil Saya. Menu ini ada untuk semua role. User dengan role EMPLOYEE hanya melihat menu ini dan menu Pengaturan (Verifikasi Dua Langkah), tanpa menu akuntansi. Setelah login, user EMPLOYEE langsung masuk ke **Slip Gaji Saya**; role lain masuk ke Dashboard.

Halaman yang tersedia:

**Slip Gaji:**

![Self Service Payslips](screenshots/self-service-payslips.png)

**Bukti Potong PPh 21:**

![Self Service Bukti Potong](screenshots/self-service-bukti-potong.png)

**Profil:**

![Self Service Profile](screenshots/self-service-profile.png)

### Mengaktifkan Self-Service

1. Buat user untuk karyawan dengan role EMPLOYEE
2. Link user ke data karyawan
3. Karyawan login dengan kredensialnya dan langsung masuk ke halaman Slip Gaji Saya

---

## Bukti Potong PPh 21

### Generate Bukti Potong Tahunan (1721-A1)

1. Buka menu **Penggajian** > **Bukti Potong**
2. Pilih tahun pajak
3. Pilih karyawan (atau semua)
4. Klik **Generate**
5. Download PDF

### Isi Bukti Potong

- Identitas pemotong (perusahaan)
- Identitas penerima (karyawan)
- Rincian penghasilan bruto
- BPJS dan biaya jabatan
- Penghasilan neto
- PTKP
- PKP
- PPh 21 terutang
- PPh 21 dipotong

### Natura dan Kenikmatan

Natura dicatat per penerima pada transaksi berstatus POSTED. Beban natura tetap dijurnal lewat transaksi biasa, misalnya ke akun 5.8.03 Beban Natura/Kenikmatan.

1. Buka detail transaksi, bagian **Penerima Natura**. Bagian ini tampil untuk pemegang izin `PAYROLL_VIEW`. Mencatat dan menghapus butuh izin `PAYROLL_CREATE`.
2. Pilih karyawan, isi nilai dan keterangan, lalu klik **Catat Penerima**. Total nilai tidak boleh melebihi total debit akun beban pada transaksi tersebut.
3. Transaksi otomatis mendapat label Natura, sehingga filter label dan laporan label mencakup transaksi ini.

Dampak ke penggajian:

- Saat payroll dihitung, natura berstatus **Menunggu payroll** yang bertanggal sampai akhir periode, pada tahun yang sama, masuk ke dasar PPh 21 karyawan. Natura yang dicatat setelah bulannya lewat masuk ke payroll berikutnya.
- Natura menambah dasar TER bulanan dan rekonsiliasi Desember. Gaji bruto kas tidak berubah. PPh 21 atas natura mengurangi gaji bersih.
- Pada 1721-A1, natura tampil pada baris **8b. Natura dan Kenikmatan** dan menambah penghasilan bruto. Hanya natura dari payroll berstatus POSTED yang dihitung. Natura lain tampil sebagai peringatan pada PDF.

Pembatasan:

- Baris natura yang sudah masuk payroll tidak bisa dihapus, dan transaksinya tidak bisa dibatalkan. Hitung ulang atau batalkan payroll tersebut lebih dulu. Payroll berstatus POSTED tidak bisa dihitung ulang.
- Nilai yang dicatat adalah nilai yang kena PPh 21. Natura yang dikecualikan PMK 66/2023 tidak perlu dicatat. Sistem tidak menghitung batas pengecualian.

---

## Contoh Lengkap: Proses Payroll Januari 2025

### Skenario

Perusahaan IT memiliki 3 karyawan:
- **Budi Santoso** - Developer, gaji Rp 10.000.000
- **Dewi Lestari** - Designer, gaji Rp 10.000.000
- **Agus Wijaya** - Project Manager, gaji Rp 10.000.000

### Data Payroll

| Item | Rumus | Jumlah |
|------|-------|--------|
| **Gaji Bruto** | 3 × Rp 10.000.000 | Rp 30.000.000 |
| **BPJS Perusahaan** | Kes 4% + TK (JHT 3.7%, JKK 0.24%, JKM 0.3%, JP 2%) | Rp 3.432.000 |
| **BPJS Karyawan** | Kes 1% + JHT 2% + JP 1% | Rp 3.000.000 |
| **PPh 21** | Progresif setelah PTKP | Rp 750.000 |
| **Gaji Bersih** | Bruto - BPJS Karyawan - PPh 21 | Rp 26.250.000 |

### Langkah 1: Posting Payroll (31 Januari 2025)

1. Buka **Penggajian** > **Payroll**
2. Klik payroll bulan Januari
3. Pastikan status APPROVED
4. Klik **Posting**

**Jurnal Otomatis:**
```
Dr. Beban Gaji                   30.000.000
Dr. Beban BPJS Perusahaan         3.432.000
    Cr. Hutang Gaji                  26.250.000
    Cr. Hutang BPJS                   6.432.000 (perusahaan + karyawan)
    Cr. Hutang PPh 21                   750.000
```

**Penjelasan:**
- **Beban total perusahaan:** Rp 33.432.000 (masuk P&L bulan Januari)
- **Kewajiban total:** Rp 33.432.000 (hutang di neraca)
- **Uang belum keluar** dari bank (masih status hutang)

### Langkah 2: Bayar Gaji (1 Februari 2025)

1. Buka **Transaksi** > **Transaksi Baru**
2. Pilih template **Bayar Hutang Gaji**
3. Isi:
   - Jumlah: Rp 26.250.000
   - Deskripsi: "Transfer gaji Januari 2025"
   - Pilih Bank BCA
4. Klik **Simpan & Posting**

**Jurnal:**
```
Dr. Hutang Gaji                  26.250.000
    Cr. Bank BCA                     26.250.000
```

**Efek:**
- ✅ Hutang Gaji lunas
- ✅ Karyawan terima transfer
- ⏳ Hutang BPJS masih Rp 6.432.000
- ⏳ Hutang PPh 21 masih Rp 750.000

### Langkah 3: Bayar BPJS (10 Februari 2025)

1. Buka **Transaksi** > **Transaksi Baru**
2. Pilih template **Bayar Hutang BPJS**
3. Isi:
   - Jumlah: Rp 6.432.000
   - Deskripsi: "Pembayaran BPJS Januari 2025"
   - Referensi: Nomor billing BPJS
   - Pilih Bank BCA
4. Klik **Simpan & Posting**

**Jurnal:**
```
Dr. Hutang BPJS                   6.432.000
    Cr. Bank BCA                      6.432.000
```

**Efek:**
- ✅ Hutang BPJS lunas
- ✅ Kewajiban BPJS selesai
- ⏳ Hutang PPh 21 masih Rp 750.000

### Langkah 4: Setor PPh 21 (10 Februari 2025)

1. Buka **Transaksi** > **Transaksi Baru**
2. Pilih template **Setor PPh 21**
3. Isi:
   - Jumlah: Rp 750.000
   - Deskripsi: "Penyetoran PPh 21 Januari 2025"
   - Referensi: Nomor BPN dari e-Billing
   - Pilih Bank BCA
4. Klik **Simpan & Posting**

**Jurnal:**
```
Dr. Hutang PPh 21                   750.000
    Cr. Bank BCA                        750.000
```

**Efek:**
- ✅ Hutang PPh 21 lunas
- ✅ Semua kewajiban payroll selesai

### Ringkasan Kas Keluar

| Tanggal | Item | Bank BCA | Status |
|---------|------|----------|--------|
| 1 Feb | Transfer gaji | (Rp 26.250.000) | ✅ |
| 10 Feb | Bayar BPJS | (Rp 6.432.000) | ✅ |
| 10 Feb | Setor PPh 21 | (Rp 750.000) | ✅ |
| **Total** | **Kas Keluar** | **(Rp 33.432.000)** | - |

**Validasi:** Total kas keluar = Total beban payroll ✅ (akuntansi akrual benar!)

### Langkah 5: Lapor SPT Masa PPh 21 (20 Februari 2025)

1. Login ke **DJP Online** (pajak.go.id)
2. Pilih **e-Filing** > **SPT Masa PPh 21**
3. Input data dari aplikasi:
   - Jumlah pegawai: 3 orang
   - PPh 21 dipotong: Rp 750.000
   - PPh 21 disetor: Rp 750.000 (lihat dari jurnal Setor PPh 21)
   - Nomor BPN: Dari referensi transaksi
4. Submit SPT

**Catatan:** Aplikasi belum generate SPT otomatis, input manual ke DJP Online.

---

## Penggajian via API

REST API tersedia untuk integrasi penggajian dengan sistem eksternal.

### Komponen Gaji

```
GET    /api/salary-components           — daftar komponen aktif
POST   /api/salary-components           — buat komponen baru
PUT    /api/salary-components/{id}       — update komponen
DELETE /api/salary-components/{id}       — nonaktifkan komponen
```

### Karyawan

```
GET    /api/employees                    — daftar karyawan (filter: active, status)
POST   /api/employees                    — buat karyawan
GET    /api/employees/{id}               — detail dengan komponen gaji
PUT    /api/employees/{id}               — update data karyawan
POST   /api/employees/{id}/salary-components    — assign komponen gaji (endDate opsional)
PUT    /api/employees/{id}/salary-components/{componentId}  — update assignment
```

### Payroll Run

```
GET    /api/payroll                      — daftar payroll (filter: year, status)
POST   /api/payroll                      — buat payroll baru (DRAFT)
GET    /api/payroll/{id}                 — detail dengan semua detail karyawan
POST   /api/payroll/{id}/additions       — tambah baris bonus atau THR
DELETE /api/payroll/{id}/additions/{id}  — hapus baris bonus atau THR
POST   /api/payroll/{id}/calculate       — hitung PPh 21 (TER Jan-Nov / rekonsiliasi Des), set CALCULATED
POST   /api/payroll/{id}/approve         — set APPROVED
POST   /api/payroll/{id}/post            — posting ke jurnal
DELETE /api/payroll/{id}                 — hapus (hanya DRAFT)
```

### 1721-A1 dan Ringkasan PPh 21

```
GET /api/payroll/employees/{id}/1721-a1?year=2025  — data 1721-A1 per karyawan
GET /api/payroll/pph21/summary?year=2025           — ringkasan PPh 21 seluruh karyawan
GET /api/payroll/reconciliation?year=2025          — beban gaji dibanding payroll, 12 bulan
GET /api/payroll/reconciliation/2025-03            — beban gaji dibanding payroll, satu bulan
```

Response 1721-A1 berisi:
- Data karyawan (NPWP, NIK, PTKP, masa kerja)
- Perhitungan (penghasilan bruto, biaya jabatan, neto, PTKP, PKP, PPh 21 terutang)
- Breakdown bulanan (gross salary dan PPh 21 per bulan)

### Jadwal Payroll Otomatis

```
GET    /api/payroll/schedule             — lihat konfigurasi jadwal
POST   /api/payroll/schedule             — buat/update jadwal
DELETE /api/payroll/schedule             — hapus jadwal
```

Request body:
```json
{
  "dayOfMonth": 28,
  "jkkRiskClass": 1,
  "autoCalculate": true,
  "autoApprove": false,
  "active": true
}
```

- `dayOfMonth`: Tanggal setiap bulan untuk auto-create payroll (1–28)
- Gaji tiap karyawan diambil dari komponen gaji karyawan tersebut
- `jkkRiskClass`: Kelas risiko JKK (1–5)
- `autoCalculate`: Otomatis hitung BPJS + PPh 21 setelah create
- `autoApprove`: Otomatis approve setelah kalkulasi
- Posting selalu manual — posting berarti pembayaran sudah dilakukan

Scheduler berjalan harian pukul 06:30. Saat startup, sistem juga memeriksa bulan sebelumnya dan bulan berjalan untuk mengejar ketinggalan jika server sempat mati.

### Skenario: Retrofit Data Payroll 2025

1. Buat komponen gaji: `POST /api/salary-components` (GAJI_POKOK, EARNING, isTaxable=true)
2. Buat karyawan: `POST /api/employees` (nama, NPWP, NIK, PTKP, hireDate)
3. Assign komponen dengan dua periode:
   - `POST /api/employees/{id}/salary-components` (amount=11253000, effectiveDate=2025-01-01, endDate=2025-04-30)
   - `POST /api/employees/{id}/salary-components` (amount=5000000, effectiveDate=2025-05-01)
4. Buat 12 payroll run: `POST /api/payroll` (periode 2025-01 s/d 2025-12)
5. Hitung masing-masing: `POST /api/payroll/{id}/calculate`
6. Generate 1721-A1: `GET /api/payroll/employees/{id}/1721-a1?year=2025`

Autentikasi: Bearer token dengan scope `tax-export:read`.

---

## Tips Penggajian

1. **Setup komponen dulu** - Sebelum input karyawan
2. **Verifikasi BPJS** - Pastikan nomor BPJS valid
3. **Review sebelum posting** - Cek perhitungan PPh 21
4. **Backup sebelum posting** - Jurnal tidak bisa di-reverse
5. **Arsip bukti potong** - Simpan PDF untuk audit

---

## Lihat Juga

- [Perpajakan](04-perpajakan.md) - Tarif PPh 21, PTKP
- [Tutorial Akuntansi](02-tutorial-akuntansi.md) - Jurnal gaji
- [Keamanan](11-keamanan-kepatuhan.md) - Enkripsi data karyawan
