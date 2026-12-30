# Repo notes for Claude

- `kappa/` — Каппа / Kappa (κ, macOS anime voice changer, formerly Amkawa Voice), `epsilon/` — Epsilon (notes/calendar app, formerly Milkys Hub),
  `nu/` — Ню / Nu (ν, VS Code-like code editor with a pty terminal), `zeta/` — Дзета / Zeta (ζ, Aseprite-like pixel-art
  editor, native .aseprite read/write), `delta/` — Дельта / Delta (δ, manga / character painting app with pressure
  brushes, layers, manga tools and After Effects-style keyframe animation), `lambda/` — Лямбда / Lambda (λ, offline
  Figma-like suite: design files, FigJam-like boards, presentations, website editor; package `lyambda` because
  `lambda` is a Python keyword), `mu/` — Мю / Mu (μ, Live2D Cubism-like VTuber model editor: cut a 2D illustration /
  PSD into parts, meshes, warp + rotation deformers, parameter keyforms, auto-rig, physics, photo studio with poses,
  live mode for OBS; own `.mu` files, PSD, Inochi2D and experimental Cubism `.moc3` export), `gamma/` — Гамма / Gamma (γ,
  screen recorder + screenshots: region / full screen, sound, global hotkeys, replay buffer «откат»; bundles the static
  ffmpeg from `imageio-ffmpeg`), `alpha/` — Альфа / Alpha (α, local Trello-like kanban: boards, lists, cards with
  labels / members / dates / checklists / attachments / covers / custom fields, drag and drop, table / calendar /
  dashboard views, Butler-like automation, Trello JSON import), `eta/` — Эта / Eta (η, Minecraft launcher: loading page, home with a
  compact instance card, live Modrinth and CurseForge catalogs (`.mrpack` / CurseForge zip install, sha1-checked mod downloads;
  CurseForge needs an API key from console.curseforge.com in settings), own instances, offline accounts, settings with «Оформление» — accent, window background, glass, side bar
  left / right / folded; `eta/launch.py` downloads Minecraft, Mojang's Java runtime, Fabric / Quilt / Forge / NeoForge and runs the game; accounts: offline, mc-ru.org, Microsoft). All target macOS 11+ Intel x64 and are built into `.dmg` by `.github/workflows/*-macos.yml` (self-test included); Эта is also built into a single Windows x64 `Eta.exe` by `.github/workflows/eta-windows.yml` (`eta/packaging/Eta-windows.spec`, `build_windows.ps1`).
  `oculusvisuals/` — OculusVisuals (formerly NaoVisual; mod id `oculusvisuals`, old `config/naovisual` is migrated on start), client Fabric visuals mod for Minecraft 26.3 (since 1.0.0; 0.x was 1.21.11; Java 25, Loom 1.19 without mappings — the game is unobfuscated, render API `com.mojang.renderpearl`, own pipelines in `core/render/OvPipelines`, screen-space world shaders (SSAO / SSR / rays / caustics / dynamic lights / glass vapor) via `core/fx/PostFx` + `WorldParams` table, shader sky via `SkyRendererMixin`, all off while an Iris shader pack is on, package `milk.oculusvisuals`,
  Gradle wrapper, JUnit 5; HUD / visuals / particles / world / other / client modules, menu on Right Shift drawn in a 966×699 grid,
  draggable HUD editor, JSON profiles in `config/oculusvisuals/`, themes, own Discord IPC; «Остров» (Dynamic Island HUD), «Музыка» page = Music Bridge (hidden since 1.4.2 — code kept in `music/`, not wired into the menu)
  (`music/`: API client local/remote/mock, own audio engine MP3/OGG/WAV, search in Audius/Jamendo, own files, no DRM/ToS bypass); built by `.github/workflows/oculusvisuals-mod.yml`,
  releases `oculusvisuals-v*`; written from scratch — never copy code or assets from other visual mods).
  `rurukasuka/` — rurukaSuka, client Fabric cosmetics mod for Minecraft 1.21.11 (wardrobe, руры, friends; talks to mc-ru.org,
  Mojang mappings, Gradle wrapper, built by `.github/workflows/rurukasuka-mod.yml`, releases `rurukasuka-v*`); Эта installs it into
  Fabric/Quilt instances as a system mod and hands over the mc-ru.org session via `config/rurukasuka_launcher.json`.
  `theta/` — Тета / Theta (θ, local GeoGuessr-like game, macOS only: Google Street View in QtWebEngine (own key, free
  Metadata API picks the pano), Mapillary panoramas (token) and Wikimedia Commons photos, own OSM slippy map for the
  guess, Natural Earth countries bundled for land-only picks and the country-streak mode; classic / streak / daily,
  local records; built into `.dmg` by `.github/workflows/theta-macos.yml`).
  `tnqko/` — TnQkoWallpaper (live video wallpapers like Wallpaper Engine, macOS 11+ Intel only: Swift + AppKit + AVFoundation,
  no third-party deps; borderless window at `kCGDesktopWindowLevel` per screen, one `AVQueuePlayer` + `AVPlayerLooper`, sound / fill /
  displays / pause on battery or fullscreen, LaunchAgent autostart; `packaging/build_macos.sh` → swiftc → `--selftest` → `.dmg`;
  `.github/workflows/tnqko-macos.yml`, releases `tnqko-v*`; no Figma design — the user asked not to).
  `tnqkomusic/` — TnQkoMusically (osu!standard-like rhythm game, macOS 11+ Intel only, same stack as TnQkoWallpaper: Swift + AppKit +
  AVFoundation, no deps; `.osu` parser + writer, slider curves L/P/B/C, `GameSession` = rules without rendering (autoplay in `--selftest`),
  `GameView` = Core Graphics + CVDisplayLink, `BeatGen` = tempo/phase detection → 3 generated difficulties for the user's own tracks,
  `.osz` via `/usr/bin/ditto`; `.github/workflows/tnqkomusic-macos.yml`, releases `tnqkomusic-v*`; own code — never copy osu! code or assets; no Figma).
  `tnqkotweaks/` — TnQkoTweaks (macOS look & behaviour tweaker, 11+ Intel, same stack: Swift + AppKit, no deps; data-driven `Catalog` of
  `defaults` keys (Dock, appearance/accent, menu bar clock, Finder, screenshots, hot corners, keyboard), written via `/usr/bin/defaults`,
  original values backed up before first change, one debounced `killall` of Dock / Finder / SystemUIServer / ControlCenter; optional
  menu-bar CPU / RAM / network counter with timer tolerance; `--selftest` redirects every domain to a test domain; `.github/workflows/tnqkotweaks-macos.yml`,
  releases `tnqkotweaks-v*`; no Figma).
- **Epsilon design lives in Figma** (file `P9vRt9ShTejyOkC7fYqWU4`, team Lotus): the UI kit and *every* screen.
  When you add or change a screen, dialog or component in Epsilon, update `epsilon/design/figma/01_ui_kit.js` /
  `02_screens.js` in the same change and run them via the Figma MCP `use_figma` tool (Starter plan has a small
  monthly MCP call limit — if it is hit, schedule a retry and tell the user).
- **Ню, Дзета, Дельта, Лямбда, Мю, Гамма, Альфа, Эта and Тета designs** follow the same rule (`theta/design/figma/*.js` → «Тета — UI»): `nu/design/figma/*.js` → Figma file «Ню — UI»,
  `zeta/design/figma/*.js` → «Дзета — UI», `delta/design/figma/*.js` → «Дельта — UI», `lambda/design/figma/*.js` →
  «Лямбда — UI», `mu/design/figma/*.js` → «Мю — UI», `gamma/design/figma/*.js` → «Гамма — UI», `alpha/design/figma/*.js` → «Альфа — UI»,
  `eta/design/figma/*.js` → «Эта — UI» (team Lotus, create them on the first run).
- Мю's `.moc3` writer can be checked against the official Cubism Core (download `live2dcubismcore.min.js`, run it in
  Node and compare drawable vertex positions with `Model.evaluate`); the Core is proprietary — never commit it.
- UI language is Russian; style is Claude-like (ivory/charcoal, terracotta #D97757 accent, serif headings, minimal animation).
