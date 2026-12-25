# GT4 Recomp Android (beta)

Gran Turismo 4 (PAL) su Android arm64, ottenuto ricompilando il codice del gioco in C++ con
[ps2-native-recomp](https://github.com/exoteric33/ps2-native-recomp) (MIT).

**Serve il tuo disco originale.** Qui non ci sono né il gioco né codice tradotto dal gioco, e non va distribuito
l'APK che ottieni: contiene il programma di GT4, protetto da copyright.

## Compilare l'APK

Oggi la procedura è manuale (uno script unico è in programma). È stata ricavata dall'ambiente in cui l'APK
è stato costruito, ma **non è stata ripetuta da zero**.

### Cosa serve

- Linux, Python 3, git, un compilatore C++, CMake e Ninja
- JDK 17
- Android SDK: platform 35, NDK `29.0.14206865`, CMake `3.31.6`
- [Gradle 8.11.1](https://services.gradle.org/distributions/gradle-8.11.1-bin.zip)
- l'immagine `.iso` del tuo GT4 PAL (SCES-51719)

### 1. Tradurre il gioco sul PC

Le patch vanno applicate alla versione `9523732` di ps2-native-recomp.

```bash
git clone https://github.com/Buon-Omba/GT4RecompAndroid.git
git clone https://github.com/exoteric33/ps2-native-recomp.git
cd ps2-native-recomp
git checkout 9523732
git apply ../GT4RecompAndroid/patches/*.patch
mkdir -p games/gt4
cp ../GT4RecompAndroid/gt4-entries.txt games/gt4/entries.txt
scripts/port.sh gt4 /percorso/del/tuo/GT4.iso --native-only
```

Lo script estrae il programma dal disco, lo traduce in `generated/gt4`, esegue il gioco sul PC senza
intervento per trovare il codice mancante e compila i programmi delle unità vettoriali.
`gt4-entries.txt` è l'elenco degli indirizzi di ingresso già noti.

### 2. Preparare il progetto Android

```bash
cd ../GT4RecompAndroid
mkdir -p third_party/SDL2 third_party/wgpu game-assets
curl -L https://github.com/libsdl-org/SDL/releases/download/release-2.32.10/SDL2-2.32.10.tar.gz \
  | tar xz -C third_party/SDL2 --strip-components=1
curl -L -o wgpu.zip https://github.com/gfx-rs/wgpu-native/releases/download/v29.0.1.1/wgpu-android-aarch64-release.zip
unzip wgpu.zip -d third_party/wgpu && rm wgpu.zip
cp ../ps2-native-recomp/games/gt4/core.elf game-assets/
cat > local.properties <<EOF
sdk.dir=$ANDROID_HOME
ps2.recomp.dir=$(cd ../ps2-native-recomp && pwd)
EOF
```

### 3. Compilare

```bash
gradle assembleRelease
```

L'APK è in `app/build/outputs/apk/release/app-release.apk`, firmato con la chiave di debug.

## Installare e giocare

1. Serve un telefono **Android 13 o successivo**, a 64 bit.
2. `adb install app/build/outputs/apk/release/app-release.apk`
3. Al primo avvio scegli l'immagine del disco, oppure copiala prima in
   `Android/data/com.gt4recomp.android/files`.

Memory card, salvataggi rapidi e log stanno nella cartella `gt4` accanto.
