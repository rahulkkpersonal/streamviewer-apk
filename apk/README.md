# StreamShare

StreamShare is a production-ready, native Android application written in Kotlin that enables instant video streaming across devices on the same Wi-Fi network. Combining a local HTTP streaming server (for hosting) and a feature-rich Media3 ExoPlayer (for viewing) into a single APK, StreamShare makes discovery seamless through Supabase integration.

StreamShare is optimized for:
- Android Phones & Tablets
- Android TV (with full D-pad remote navigation)

---

## Architecture & How It Works

```
[Host Device] --- (Registers Stream Metadata) ---> [Supabase]
      │                                                │
 (Starts Local                                  (Auto-Discovers
  HTTP Server)                                   Active Hosts)
      │                                                │
      ▼                                                ▼
[Local HTTP Stream] <======== (Same Wi-Fi) ======== [Viewer Device]
```

1. **Host Device**: Selects a local video file, runs a local socket-based HTTP server, and publishes stream information (IP, port, title, viewer count) to Supabase.
2. **Viewer Device**: Queries Supabase for active hosts, selects a stream, and plays it instantly using ExoPlayer.
3. **HTTP Range Requests**: The custom local server fully supports HTTP Range requests, enabling instant seeking, fast forwarding, and rewinding directly from the viewer's ExoPlayer without having to download or buffer the full video file.

---

## Supabase Database Schema

To enable stream auto-discovery, you must set up a table named `streams` in your Supabase project.

```sql
create table public.streams (
  id uuid not null default gen_random_uuid(),
  device_name text not null,
  title text not null,
  thumbnail text null,
  local_ip text not null,
  port integer not null,
  viewer_count integer not null default 0,
  status text not null default 'online'::text,
  last_heartbeat timestamp with time zone not null default now(),
  created_at timestamp with time zone not null default now(),
  constraint streams_pkey primary key (id)
);

-- Enable Row Level Security (RLS) or allow public anonymous access for this local app
alter table public.streams enable row level security;

-- Create policy to allow anonymous inserts, updates, and reads
create policy "Allow public anonymous select" on public.streams for select using (true);
create policy "Allow public anonymous insert" on public.streams for insert with check (true);
create policy "Allow public anonymous update" on public.streams for update using (true);
```

Configure your **Supabase URL** and **Supabase Anon Key** inside the **Settings** screen of the StreamShare application.

---

## Playback Features
- **Broad Format Support**: MP4, MKV, AVI, MOV, WEBM, M4V, H.264, H.265/HEVC, and high-fidelity audio (AAC, AC3, EAC3).
- **Subtitles**: Full support for embedded tracks and external subtitle files (SRT, VTT).
- **Resume Playback**: Tracks your watch history by title and prompts to resume where you left off.
- **Playback Speed**: Adjust speed dynamically from `0.5x` up to `2.0x`.
- **Picture-in-Picture (PiP)**: Standard Android PiP allows users to keep watching while multitasking.
- **Background Playback**: Continues audio streaming when leaving the player or turning off the screen.

---

## Build Instructions

### Prerequisites
- JDK 17
- Android SDK (API 24 to API 36)

To set your path or run commands, locate your JDK installation (e.g. `C:\Users\HP\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2` or standard JDK folder).

### 1. Build Debug APK
Run the following Gradle command from the root project directory:
```bash
# On Windows PowerShell
$env:JAVA_HOME="C:\Users\HP\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2"; ./gradlew assembleDebug

# On Linux/macOS
export JAVA_HOME="/path/to/jdk17"; ./gradlew assembleDebug
```
The output APK will be located at:
`app/build/outputs/apk/debug/app-debug.apk`

### 2. Build Release APK (Unsigned)
```bash
$env:JAVA_HOME="C:\Users\HP\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2"; ./gradlew assembleRelease
```
The output APK will be located at:
`app/build/outputs/apk/release/app-release-unsigned.apk`

### 3. Generate a Signed Release APK
To generate a signed APK, configure `signingConfigs` in `app/build.gradle.kts` or sign the unsigned APK manually using `apksigner`.

#### Setup build.gradle.kts Signing
Add your keystore properties to `gradle.properties`:
```properties
RELEASE_STORE_FILE=my-release-key.jks
RELEASE_STORE_PASSWORD=your_keystore_password
RELEASE_KEY_ALIAS=your_key_alias
RELEASE_KEY_PASSWORD=your_key_password
```

Add the configuration inside the `android` block in `app/build.gradle.kts`:
```kotlin
android {
    ...
    signingConfigs {
        create("release") {
            storeFile = file(project.property("RELEASE_STORE_FILE") as String)
            storePassword = project.property("RELEASE_STORE_PASSWORD") as String
            keyAlias = project.property("RELEASE_KEY_ALIAS") as String
            keyPassword = project.property("RELEASE_KEY_PASSWORD") as String
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
```
Then execute:
```bash
$env:JAVA_HOME="C:\Users\HP\.gradle\jdks\eclipse_adoptium-17-amd64-windows.2"; ./gradlew assembleRelease
```

---

## Operating Instructions

### As a Host:
1. Ensure both devices are on the same Wi-Fi connection.
2. Select **Host Stream** from the Home dashboard.
3. Tap the file card to select a local video file (MP4, MKV, etc.).
4. Enter a custom display title and tap **Go Live**.
5. The screen will display the server state, connection details, and live viewer count.

### As a Viewer:
1. Connect to the same Wi-Fi.
2. Select **Join Stream** from the Home dashboard.
3. The app auto-discovers active hosts. Select a stream card.
4. (Optional) Load an external subtitle file (.srt, .vtt) by clicking **Select File**.
5. Tap **Watch Now** to play instantly.

### On Android TV:
- Use your remote's **D-pad (Arrows)** to navigate across menu cards. Focusable cards show a highlighted neon colored border.
- Press **Center / Enter** to trigger card clicks and Play/Pause.
- During video playback, use **Left / Right** arrows to seek back/forward by 10 seconds, and **Back** arrow to exit.
