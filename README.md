![DevXYZ123 VPN](banner-devxyz123-vpn-1280x640.jpg)
# DevXYZ123 VPN

Aplikasi VPN Android berbasis mesin WireGuard resmi, dibuat untuk server VPS sendiri.
Pengguna menempel konfigurasi WireGuard (`.conf`), menekan **Sambungkan**, lalu menyetujui izin VPN Android.

## Cara mendapatkan APK dari GitHub

1. Buat repository baru di GitHub, misalnya `Devxyz123-vpn-android`.
2. Unggah semua isi folder ini ke repository tersebut, termasuk folder `.github`.
3. Buka tab **Actions** di repository.
4. Pilih workflow **Build APK DevXYZ123 VPN**, lalu tekan **Run workflow**.
5. Tunggu sampai selesai, buka hasil run-nya, lalu unduh artifact **devxyz123-vpn-apk**.
6. Di dalam artifact ada `app-debug.apk`, pasang file itu di HP.

APK debug ini untuk dipakai dan diuji sendiri. Untuk dipasang di Play Store, aplikasi harus dibangun versi release dan ditandatangani dengan keystore sendiri.

## Cara memakai

1. Siapkan server WireGuard di VPS kamu, misalnya memakai script DevXYZ123 Tunneling.
2. Buat akun WireGuard di server, salin konfigurasi kliennya.
3. Tempel konfigurasi itu di aplikasi, tekan **Sambungkan**.
4. Setujui permintaan izin VPN dari Android.

Contoh bentuk konfigurasi:

```ini
[Interface]
PrivateKey = ISI_PRIVATE_KEY_KAMU
Address = 10.0.0.2/32
DNS = 1.1.1.1

[Peer]
PublicKey = ISI_PUBLIC_KEY_SERVER
Endpoint = domainkamu.com:51820
AllowedIPs = 0.0.0.0/0
PersistentKeepalive = 25
```

## Keamanan

- Konfigurasi berisi `PrivateKey`. Jangan pernah mengunggah konfigurasi asli, kata sandi, atau token ke repository publik.
- Aplikasi ini tidak menyediakan server gratis. Kamu tetap membutuhkan VPS sendiri.
- VPN tidak membuat kuota gratis dan tidak menembus FUP operator.

## Teknologi

- Kotlin, Android SDK 34
- Mesin tunnel: `com.wireguard.android:tunnel` (WireGuard resmi)
- Build APK otomatis memakai GitHub Actions
