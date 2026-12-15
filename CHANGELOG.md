# Changelog

All notable changes to miwayomi.

## [v1.2] - 2026-12-16

### Added
- **Browse screen**: dedicated Browse tab separating **Anime** and **Manga** sources into alphabetical language groups (`All`, `English`, etc.), with a multi-select language filter popup, per-source visibility toggles (`POST /api/v1/extensions/sources/toggle`), and `Select all` / `Deselect all` actions.
- **Categories & Library separation**:
  - Separate **Library** (`library`, `library_categories`, `/api/v1/library*`) and **Favorites** (`favorites`, `/api/v1/favorites*`) stores — adding to a category (`＋ Add to library`) keeps Favorites clean as a quick-access list for explicitly starred items.
  - **Categories** management screen under **Settings → Categories** (`/api/v1/categories`) to create, rename, and delete Anime and Manga categories; adding to library auto-creates/uses `Default` when none exist or auto-assigns when only one category exists.
- **Reading & watch history**: added `read_history` SQLite table and `/api/v1/history/read` API, plus a dedicated **History** view under Favorites showing both Anime watch history and Manga reading history.
- **Manga `getMangaUpdate` API**: added `SMangaUpdate` and `MangaSource.getMangaUpdate(...)` (with `supervisorScope` fallback to `getMangaDetails`/`getChapterList` for older extensions).
- **Updated docs links**: pointed website/docs download links (`docs/index.html`, `docs/index.md`, `docs/documentation.html`, `webui/docs.html`) to `FatVenom/miwayomi-fork` releases.

### Changed
- **Animiru-inspired Extension Manager UI**: split Installed vs. Repositories into clean tabs, added installed search, extension info modal (version, language, `18+` badge), inline per-source configuration (`⚙`) and visibility checkboxes, and an inline uninstall button with confirmation.
- **Home sidebar**: replaced the source list with **Favorites**, **History**, and custom **Anime / Manga categories** (with `All / Manga / Anime` filter tabs).
- **API update alignment**: `/api/v1/manga/{id}/details|chapters` and `/api/v1/anime/{id}/details|episodes` now call `getMangaUpdate` / `getAnimeEpisodeUpdate`.
- **Clean startup**: removed automatic registration of the built-in `Demo` and `MockCF` test sources on startup.

### Fixed
- **Modern `extensions-lib >= 1.5` compatibility**: fixed `AbstractMethodError` (`mangaDetailsParse`/`chapterListParse`) on extensions such as `ahrigallery-v1.6.1`, and defaulted `url`, `title`, and `name` to `""` (instead of `lateinit var`) on `SMangaImpl`, `SAnimeImpl`, `SChapterImpl`, and `SEpisodeImpl` to prevent `UninitializedPropertyAccessException`.
- **Bytecode repair (`JarFixer` v6)**: extended `fixPhantomObjectConsumer` (`findDirectStoredTarget`) to resolve `NEW java/lang/Object ... ASTORE/ALOAD ... PUTSTATIC|PUTFIELD|CHECKCAST` patterns in `dex2jar`-converted serializers (`VerifyError` in `r.<clinit>()`), bumping `FIX_MARKER` to `META-INF/miwayomi-jarfixed-v6`.

---

## [v1.1] - 2026-12-15

### Added
- **Authentication front screen & session guard**: added first-run setup and sign-in page (`login.html`), `AuthManager` (PBKDF2-HMAC-SHA256 password hashing, signed `HttpOnly` session cookies persisted in SQLite, Basic Auth support, per-IP login rate limiting), `/api/v1/auth/*` endpoints, Settings account controls (sign out / password change), and `--no-auth` / `--auth-user` / `--auth-pass` (`MIWAYOMI_NO_AUTH`, `MIWAYOMI_USER`, `MIWAYOMI_PASS`).
- **Auto-update opt-out**: added `--no-update` CLI flag and `MIWAYOMI_NO_UPDATE` env var for custom/forked builds.
- **Player subtitle tracks**: WebUI `<video>` player now attaches `subtitleTracks` from `VideoDto` via `/api/v1/proxy`.

### Fixed
- **Bytecode repair (`JarFixer` v5)**:
  - Added selective `StackMapTable` verification and `COMPUTE_FRAMES` repair with an in-jar `ClassNode`-aware `getCommonSuperClass` resolver (`VerifyError: Expecting a stackmap frame`).
  - Replaced linear `pendingDup` tracking with a JVM stack/local dataflow tracker (`ASTORE`/`ALOAD`, branches, switches, `try/catch`, constructor-signature disambiguation).
  - Added repair for `dex2jar` enum `<clinit>()` (`new java/lang/Enum` + `Enum.<init>`), phantom `new java/lang/Object` consumer inference, and abstract `ContinuationImpl` allocations in Kotlin `suspend` functions.
- **Extension install error handling**: `ExtensionManager` no longer registers `0`-source zombie extensions when instantiation throws, and failed installs clean up downloaded `.apk`/`.jar` files.
- **Cloudflare UA persistence**: `CloudflareInterceptor` now saves `solution.userAgent` via `CfResolvedUa.set` after FlareSolverr solves a challenge.
- **HLS / DASH streaming proxy**:
  - Rewritten playlist/manifest URLs now use `X-Forwarded-Proto` / `X-Forwarded-Host` / `Host` instead of the internal container hostname and port.
  - `StreamProxy` rewrites all `URI="..."` attributes per line and resolves relative URIs safely when URLs contain query strings with `/`.
  - Streaming proxy clients clear the 2-minute `callTimeout` so long video streams aren't cut off mid-playback, and `proxyStream` suppresses noisy client-abort disconnect stacktraces.
- **WebUI player & AniList sync**: destroys previous `hls.js` / `dash.js` instances when switching qualities or leaving the player, preserves timestamp across quality switches, marks episodes `completed` instead of deleting watch history on `ended`, and only triggers AniList progress sync once an episode is completed (≥85% or `ended`).

---

## [v0.2.9] - 2026-08-13

### Fixed
- **"Continue watching" no longer repeats the same anime**: watch-history
  entries are stored per episode, so the home row previously showed one card
  per watched episode of the same title. It now shows a single card per anime
  (resuming the most recently watched episode), and trailing slashes are
  stripped from URLs so harmless URL variations never create duplicates.
- Added a regression test for the above de-duplication logic
  (`scripts/test-watch-dedup.js`).

---

## [v0.2.8] - 2026-08-12

### Added
- **Docker**: a `Dockerfile` + `docker-compose.yml` run the server on a slim
  **JRE 21** (no JDK, no browser) with a **FlareSolverr sidecar** built from
  source inside a Python virtualenv; a named volume keeps the data directory
  (SQLite, extensions, cookies) across restarts.
- **GHCR images**: CI builds and publishes `ghcr.io/miwayomi/miwayomi` and
  `ghcr.io/miwayomi/flaresolverr` (multi-arch `linux/amd64` + `linux/arm64`)
  on every push to `main` and every release, with `latest`/semver/`sha` tags.

### Changed
- **Cloudflare solved via FlareSolverr only**: the manual Cloudflare modal
  (which launched its own headless Chrome over CDP) was removed. Challenges
  are now resolved exclusively by FlareSolverr, the `--chrome` flag is gone,
  and no browser is bundled with the server.

---

## [v0.2.7] - 2026-08-12

### Added
- **Extensions loaded and saved in the database**: installed extensions are now
  registered in the server's SQLite database (new `extensions` table), so the
  installed list is restored from the database on every start and shown in the
  Extensions tab without needing any repository.
- **Repository URLs persist**: repository index URLs you add from the
  Extensions tab are saved in the database and restored automatically, so you
  don't have to re-enter them next time.
- **Extensions tab improvements**: when no repository is configured it now
  lists the locally installed extensions; repositories can still be added,
  removed and switched at any time.

---

## [v0.2.6] - 2026-08-11

### Added
- **Watch history in the database**: anime watch progress is now persisted
  server-side in SQLite (new `watch_history` table and `/api/v1/watch` API),
  so "Continue watching" and exact resume positions survive restarts and work
  from any browser.
- **AniList sync**: connect your own AniList account from Settings (OAuth) and
  miwayomi pushes your watched-episode progress to AniList automatically
  (with an option to toggle it).
- **Player improvements**:
  - Invert episode order button (newest/oldest) in the detail view and the
    player episode list.
  - Auto-play the next episode when the current one finishes (toggleable).
  - Auto-select the best video source automatically (toggleable).
  - ↺ Restart button to reset the current episode.

---

## [v0.2.5] - 2026-08-11

### Fixed
- **Search HTTP 500 on some extensions**: extension jars produced by the DEX→JVM
  conversion (dex2jar) could contain an invalid `invokespecial <init>` owner on
  `new T; dup; ...` constructions, making the JVM verifier reject the filter
  classes (`VerifyError`) and every search return HTTP 500. The server now
  repairs the corrupted constructor owner to the constructed type, applies the
  repair to every extension jar on first load (tracked via a marker entry), and
  preserves the original stack map frames so valid classes are never rewritten.
- **Manga extensions from repos that publish desktop JVM jars** now use those
  jars directly instead of converting the APK, avoiding the conversion
  corruption entirely.
- **Manga extension search**: removed `IgnoreGzipInterceptor` and
  `BrotliInterceptor` from the default OkHttp client (newer manga extensions
  require a default client without them) and upgraded OkHttp to 5.4.0
  (adding `okhttp-zstd`) so `okhttp3.CompressionInterceptor` is available.
- **Newer manga extension compatibility**: added the `memo` field to
  `SManga`/`SChapter` and their implementations.

---

## [v0.2.4] - 2026-08-10

### Fixed
- **Startup gate no longer hangs**: the "Checking for updates…" screen waited for the server's GitHub check, which could take ~45s on slow networks and made the app appear stuck. It now uses only the local update state and opens the app in a few seconds regardless of network speed; updates are still applied/relaunched automatically when one is ready.

---

## [v0.2.3] - 2026-08-10

### Added
- **In-app updater (all platforms)**: the server now applies a downloaded update itself at startup by replacing the running jar (works on macOS/Linux even without a launcher script; on Windows the launcher still handles the swap because the running jar is locked). A `/api/v1/update/relaunch` endpoint restarts the server with the same command line and arguments.
- **Startup gate**: `/` now shows a "Checking for updates…" screen before the WebUI. It waits for the update check, applies/downloads/relaunches as needed, and only redirects to the app (`/index.html`) once the server is up to date.

### Fixed
- Previously the downloaded update was never applied when running `java -jar` directly on macOS/Linux (only the Windows launcher applied it). The update is now applied from within the jar itself.

---

## [v0.2.2] - 2026-08-10

### Fixed
- **Search HTTP 500**: search no longer forces `source.getFilterList()` on every request. Some extensions' `getFilterList()` throws `InstantiationError` (abstract filter classes instantiated in minified builds), which made every search return HTTP 500. Like Tachiyomi/Aniyomi, a plain text search now falls back to an empty filter list when `getFilterList()` fails.
- The 500 error handler now prints the full stack trace to ease diagnosis.
- Fixed a leftover Spanish log message (all logs are now English).

---

## [v0.2.1] - 2026-08-09

### Added
- **Extensions from source**: miwayomi can now load extensions compiled directly from Kotlin source as JVM jars (a jar with a `META-INF/miwayomi-extension.json` marker is picked up automatically from `data/extensions/`). Bytecode produced by the Kotlin compiler is clean — no `VerifyError` from dex conversion.
- `scripts/compile-extension.sh`: compiles a simple extension from its source (against the bundled JVM extension library) and packages it into a loadable jar.

### Changed
- `HttpSource.chapterPageParse` is now optional (`open`) instead of abstract, matching `extensions-lib >= 1.4` where the method was removed. This lets modern keiyoushi sources compile to JVM without implementing deprecated APIs.
- **Global dex→JVM fixer improvements** (`JarFixer`): more robust handling of R8-obfuscated APKs — constructor super-calls, phantom `new Object`, lazy-lambda `<init>` owners, and synthesized missing constructors with correct load opcodes. Applied uniformly to every APK (not per-extension).

### Fixed
- Extension loading is more reliable across the ecosystem with zero regressions (validated: manga 9 / anime 13, no errors).

---

## [v0.2.0] - 2026-08-09

### Added
- **Desktop launcher**: `./miwayomi` (macOS/Linux) and `miwayomi.bat` (Windows) — picks a free port, opens the app in its own Chrome/Edge window, and stops the server when the window closes.
- **Auto-update**: server checks GitHub for new releases, downloads the new jar, and applies it on next launch (banner + `GET /api/v1/update`).
- **Windows installer**: NSIS `miwayomi-setup.exe` (per-user install, Start Menu/Desktop shortcuts, optional bundled JRE).
- **Docs**: reorganized `README.md` and added `docs/` with direct download links.
- Optional port (`--port`/`-p`), `--host`, `--no-open` CLI options.

---

## [v0.1.4] - 2026-08-09

### Fixed
- Infinite scroll deduplication: repeated results from sources with `hasNextPage=true` forever are filtered by URL and the grid stops cleanly.

---

## [v0.1.3] - 2026-08-09

### Added
- Infinite scroll in catalogs (grid, no horizontal scroll).

---

## [v0.1.2] - 2026-08-08

### Added
- Logo in the header.

---

## [v0.1.1] - 2026-08-08

### Added
- Language filter in the extension manager.
- Working back button (SPA navigation stack).
- Install/uninstall no longer jumps to the top of the page.
