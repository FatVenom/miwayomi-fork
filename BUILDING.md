# Building miwayomi from source

This fork is primarily intended to be built and run as a **Docker container** (no prebuilt GitHub Releases are published by default). If you want a plain JAR or Windows installer, you can build any target yourself using the instructions below.

---

## 1. Docker (recommended)

### Option A — Full stack (`miwayomi` + FlareSolverr)

```bash
git clone https://github.com/FatVenom/miwayomi-fork.git
cd miwayomi-fork
docker compose up -d --build
```

### Option B — Standalone container (reusing an existing FlareSolverr stack)

Build the image locally (`gradle:8.10.2-jdk21` build stage + `eclipse-temurin:21-jre` runtime stage):

```bash
docker build -t miwayomi-fork:latest .
docker volume create miwayomi-data

docker run -d \
  --name miwayomi \
  --network suwayomi_default \
  -p 127.0.0.1:4567:4567 \
  -v miwayomi-data:/data \
  -e FLARESOLVERR_URL=http://flaresolverr:8191 \
  -e MIWAYOMI_NO_UPDATE=true \
  --restart unless-stopped \
  miwayomi-fork:latest
```

#### Useful Docker environment variables

| Variable | Example | Purpose |
| -------- | ------- | ------- |
| `FLARESOLVERR_URL` | `http://flaresolverr:8191` | FlareSolverr URL (set `""` to disable) |
| `MIWAYOMI_NO_UPDATE` | `true` | Disable GitHub auto-update checks on custom builds |
| `MIWAYOMI_USER` / `MIWAYOMI_PASS` | `admin` / `secret` | Lock login credentials via env (skip first-run web setup) |
| `MIWAYOMI_NO_AUTH` | `true` | Disable the authentication front screen |
| `JAVA_OPTS` | `-Xmx512m -Xms64m ...` | Tune JVM memory and GC flags |

> **IPv6 note:** Some extension hosts/CDNs only respond or avoid ISP SNI filtering over IPv6. If extensions fail with `Network is unreachable` inside Docker, also connect the container to an IPv6-enabled Docker bridge (`docker network connect v6-net miwayomi`).

---

## 2. Cross-platform fat JAR (`miwayomi-all.jar`)

Requires **JDK 21** (the Gradle wrapper downloads Gradle 8.10.2 automatically):

```bash
# Linux / macOS
./gradlew :server:shadowJar --no-daemon

# Windows (PowerShell / CMD)
.\gradlew.bat :server:shadowJar --no-daemon
```

Output: `server/build/libs/miwayomi-all.jar`

Run it directly:

```bash
java -jar server/build/libs/miwayomi-all.jar --port 4567 --data ./data
```

Or launch the desktop window wrapper (`./miwayomi` on Linux/macOS, `miwayomi.bat` on Windows).

---

## 3. Windows installers (optional)

### A) Standalone Windows installer with bundled JRE (`jpackage`)

Requires **JDK 21** and **WiX Toolset** on Windows:

```powershell
.\gradlew.bat :server:shadowJar --no-daemon
mkdir dist -Force | Out-Null
jpackage `
  --input server/build/libs `
  --main-jar miwayomi-all.jar `
  --main-class miwayomi.desktop.DesktopMainKt `
  --name miwayomi `
  --type exe `
  --app-version "1.1" `
  --vendor miwayomi `
  --win-menu `
  --win-shortcut `
  --dest dist
```

Output: `dist/miwayomi-1.1.exe` (includes its own JRE; no Java required on the target PC).

### B) Lightweight Windows installer without JRE (`-nojre` via NSIS)

Can be built from Linux or macOS without a Windows machine (requires **JDK 21** on the target PC unless you pass `JRE_ZIP`):

```bash
# Install NSIS:
#   Ubuntu/Debian: sudo apt install nsis
#   macOS:         brew install nsis
#   Arch:          yay -S nsis

./gradlew :server:shadowJar --no-daemon
./packaging/build-installer.sh 1.1
# Output: packaging/dist/miwayomi-setup.exe
```

To bundle a Windows JRE into the NSIS installer instead:

```bash
JRE_ZIP=/path/to/temurin-21-jdk_windows-x64_bin.zip ./packaging/build-installer.sh 1.1
```

---

## 4. Headless server (without Docker)

```bash
./gradlew :server:installDist && ./gradlew --stop
./start.sh
```
