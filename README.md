# WorldBox Mod Launcher 1.0.0

## Build dari HP (Termux + GitHub)
    unzip WorldBoxModLauncher.zip && cd WorldBoxModLauncher
    git init && git add . && git commit -m init && git branch -M main
    git remote add origin https://github.com/USER/REPO.git && git push -u origin main
Buka tab Actions di GitHub, unduh artifact `apk`.
Android Studio: buka folder ini (Gradle 8.9, JDK 17).

## Format paket mod (ZIP, mod.json di root atau satu folder di dalam)
    {"name":"Contoh","version":"1.0","author":"Dika","description":"...",
     "gameVersions":["ISI_VERSI_GAME"],"minAndroid":29,"loader":"NeoModLoader","dependencies":[]}

## Batasan
- Belum pernah dikompilasi atau diuji.
- "Pasang" hanya menyalin file ke folder pilihanmu; mod dijalankan oleh loader.
- Release APK perlu signing config dengan keystore milikmu.
- Belum ada: ikon per mod, enable/disable, deteksi loader otomatis, riwayat hasil kompatibilitas.
