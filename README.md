<p align="center">
  <img src="assets/icon-only.png" width="140" alt="GeoCam App Icon" />
</p>

# GeoCam – Open-Source GPS Map Camera for Android

**GeoCam is a free, open-source geotag photo and video camera app for Android.** Every photo and recorded video is stamped with a live **satellite/street map thumbnail** (with optional directional FOV cone), a scannable **Google Maps link QR code**, a **floating N/E/S/W compass dial**, your short address, coordinates, date and time, and optional organisation branding. It also displays live satellite data (GPS, GLONASS, Galileo, BeiDou, QZSS, SBAS and NavIC).

Useful for site surveys, solar and electrical installations, inspections, field work, construction progress tracking, deliveries and attendance proof.

[**Download the latest APK**](https://github.com/udaykumarmamidi/geocam/releases/latest) · [**Source & Issues**](https://github.com/udaykumarmamidi/geocam/issues) · Android 14 and newer

## Features

- **Photo & Video recording with full feature parity:**
  - Live GPS stamp burned into photos, web videos (canvas compositor), and native Android MP4 videos (CameraX `OverlayEffect`)
  - Pause/resume recording, optional microphone audio toggle (graceful silent fallback), torch, zoom, tap-to-focus, exposure slider, grid lines, timer (`3 s` / `10 s`), and quality (`Standard` 720p / `High` 1080p)
  - Sideways photos and videos are saved in landscape; UI icons rotate with the phone
- **Full-width bottom banner stamp:**
  - **Left:** `1:1` square **satellite map thumbnail** (keyless Esri World Imagery by default, Google Maps `satellite` with your own API key, or Street map layer) with red teardrop pin, optional translucent blue **FOV direction cone**, and source label
  - **Center:** Bold place title + inline flag/ISO badge, clean **short address** (House/Plot no if available, Area, City, State & Pincode), latitude & longitude, **`Today | Date | Time`** (+ optional GMT offset), **Organisation / project name** row (logo, name, optional `SIGNED` / `GeoCam` badge), **custom text below** organisation name, and optional per-shot note
  - **Right:** `1:1` square crisp white **QR code** linking directly to `https://maps.google.com/?q=<lat>,<lon>` (offline via `qrcode.js` and ZXing)
- **Built-in style floating compass dial:**
  - Circular **N / E / S / W** compass badge floating directly above the QR code with 30° degree ring ticks, active cardinal letter highlight, red/blue needle, and low-accuracy calibration hint dot
  - Uses gimbal-lock-free **3D horizontal vector projection** (back camera `-Z` ray when upright, `+Y` edge when flat) with adaptive smoothing and accelerometer + magnetometer fallback
  - Configurable **direction style** (`Dial`, `90° E`, `Full`, `Facing`, `16-pt`), **dial theme** (`Light` / `Dark glass`), **Magnetic north (`°M`)** suffix, and **Map FOV cone**
- **Rich Settings screen:**
  - **Stamp date** selector (`Phone` | `DD/MM` | `MM/DD` | `Y-M-D`) with live preview
  - **Compass & direction** controls
  - **Stamp fields** toggles (collapsible `More fields` / `Fewer fields`)
  - **Organisation** branding (name, fixed text on every photo/video, logo picker)
  - **Location & note**, **Camera** (`Map layer`, grid, timer, quality, audio), and **Debug** auto-tests
- **Satellite information:** satellites in use, per-system counts, signal strength and dual-frequency (L5) status (GPS first, mobile network backup)
- **Real lens zoom:** `0.5x`, `1x`, `2x`, `5x` and more on supported devices, plus pinch-to-zoom (CameraX)
- **Unified Gallery & Viewer:** saves photos to `Pictures/GeoCam` and videos to `Movies/GeoCam` with in-app playback, external player fallback, save, share (with Google Maps link), open-in-maps, and delete
- **Battery friendly:** GPS, compass sensors and camera stop cleanly when the app goes to the background

## Install

1. Open the [**Releases**](https://github.com/udaykumarmamidi/geocam/releases) page.
2. Download the latest `GeoCam-*.apk` file to your phone.
3. Open it and allow **install unknown apps** if Android asks.
4. Allow **Camera**, **Location**, and (for video sound) **Microphone** permissions when prompted.

## Privacy

GeoCam has no account, no ads and no analytics. Photos, videos, logos and settings stay on your phone.

To fetch the address and map thumbnail, the app sends your current coordinates to:

- **OpenStreetMap Nominatim** (reverse geocoding) and **Esri World Imagery / OpenStreetMap** (map tiles) by default
- **Google Maps** (Geocoding and Static Satellite Maps) only if you enter your own API key in Settings

Your Google API key is stored only on your phone.

## Build it yourself

The project is a web app (`www/index.html` + `www/qrcode.js`) wrapped with [Capacitor](https://capacitorjs.com/), plus native Android plugins in `native/` for the camera (CameraX 1.4.2 + `OverlayEffect`), video QR rendering (ZXing), satellite & compass sensors (`GnssStatus` + `TYPE_ROTATION_VECTOR`), and gallery/sharing.

### Automatic APK build (GitHub Actions)

1. Open the [**Actions**](https://github.com/udaykumarmamidi/geocam/actions) tab and run **Build APK**, or publish a release tag starting with `v`.
2. Download `GeoCam-*.apk` from the workflow artifact or release page.

### Local build

Requirements: **Node.js 20+**, **Java 17**, and the **Android SDK** (API 34+). Follow the exact steps in [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml):

```bash
npm install
npx cap add android
# Copy native/*.java into android/app/src/main/java/com/geocam/app/
# Add CameraX 1.4.2, ZXing 3.5.3, RECORD_AUDIO/CAMERA/LOCATION permissions & icons
npx cap sync android
cd android && ./gradlew assembleDebug
```

## Project structure

| Path | What it is |
| --- | --- |
| `www/index.html` | Main app UI, live overlay banner, compass SVG, web recorder & Settings |
| `www/qrcode.js` | Offline QR code generator for live preview, photos & web videos |
| `native/NativeCamPlugin.java` | CameraX photo/video capture, `OverlayEffect`, zoom, flash/torch, focus & EV |
| `native/StampOverlayRenderer.java` | Native Canvas renderer for live MP4 video stamp, map FOV cone, QR (ZXing) & compass |
| `native/GnssPlugin.java` | GPS/network location, satellite status & gimbal-lock-free compass sensor |
| `native/GalleryPlugin.java` | MediaStore photo/video save, share, delete & device diagnostics |
| `assets/` | Custom app icon and adaptive icon layers |
| `.github/workflows/build-apk.yml` | Automatic Android APK build workflow |
| `reports/` | Documentation for optional anonymous test reports |
| `worker/` | Optional Cloudflare Worker source for receiving test reports |

## Contributing

Bug reports, feature ideas and pull requests are welcome on [udaykumarmamidi/geocam](https://github.com/udaykumarmamidi/geocam/issues). When reporting a bug, please include your phone model, Android version, and the diagnostic text shown at the bottom of **Settings → Debug**.

## Credits

- Satellite imagery © Esri World Imagery; map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors
- Built with [Capacitor](https://capacitorjs.com/), [AndroidX CameraX](https://developer.android.com/media/camera/camerax), [ZXing](https://github.com/zxing/zxing), and [qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator)

## License

Released under the [MIT License](LICENSE).
