<div align="center">

<img src="docs/logo.png" width="132" alt="Amnezia MT" />

# Amnezia MT

**Android AmneziaWG client with several simultaneous tunnels  
and per-app, per-domain and per-IP routing.**

[![Latest release](https://img.shields.io/github/v/release/Skeltx/Amnezia-MT?style=flat-square&label=release&color=2ea043)](https://github.com/Skeltx/Amnezia-MT/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/Skeltx/Amnezia-MT/ci.yml?branch=master&style=flat-square&label=CI)](https://github.com/Skeltx/Amnezia-MT/actions/workflows/ci.yml)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-8957e5?style=flat-square)](LICENSE)
[![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/Skeltx/Amnezia-MT#requirements)

[Download APK](https://github.com/Skeltx/Amnezia-MT/releases/latest) ·
[Routing](docs/ROUTING.md) ·
[Plugins](docs/PLUGINS.md) ·
[Themes](docs/THEMES.md) ·
[Architecture](docs/ARCHITECTURE.md) ·
[Releases](docs/RELEASES.md) ·
[Русский](README.md)

</div>

---

**Amnezia MT** is a fork of [AmneziaWG for Android](https://github.com/amnezia-vpn/amneziawg-android)
with a [sing-box-lx](https://github.com/Leadaxe/sing-box-lx) routing core. One Android
`VpnService` hosts one TUN and any number of AmneziaWG/WireGuard endpoints; routing rules decide
which endpoint a package, domain or subnet uses.

## Features

- **Several tunnels at once** — one TUN, N active AmneziaWG endpoints.
- **Per-app routing** — `com.android.chrome` → one tunnel, a bank app → another, the rest → direct.
- **Per-domain routing** — matched after TLS/HTTP/QUIC sniffing, including subdomains.
- **Per-IP/CIDR routing** — send, bypass or block individual subnets.
- **Default route** — `Direct`, `Block` or any active tunnel.
- **AmneziaWG 1.x–3.x** — `Jc/Jmin/Jmax`, `S1–S4`, `H1–H4`, `I1–I5`, padding and 3.x timings
  are passed to the engine as-is.
- **Profile badge** — `AWGWarpNN_….conf` files from awgconfig.com show their profile
  (1.5 / 2.0 / 3.0 / 3.1) as a coloured badge on the tunnel avatar.
- **Themes** — eight palettes, Material You dynamic colour on Android 12+, custom themes
  loaded from GitHub, plus system/light/dark mode and system/English/Russian language.
- **Routing plugins** - rule packs from GitHub; the official catalog is downloaded on first
  open, and "Russian Domens" bypasses the VPN for Russian banks and sites. A built-in
  **Telegram WS** module runs a local MTProto-over-WebSocket proxy for Telegram only.
- **In-app updates** — checks GitHub Releases and shows a banner on the main screen; a tap
  downloads the APK, verifies its signature and opens the system installer.
- **No root, no analytics** — keys and rules stay on the device.
- **Tablets** — a two-pane master/detail layout in portrait and landscape, with forms capped
  at a readable width.

## Screenshots

| Main (light) | Main (dark) | Routing |
|:---:|:---:|:---:|
| <img src="docs/screens/main-light.png" width="300" alt="Light theme" /> | <img src="docs/screens/main-dark.png" width="300" alt="Dark theme" /> | <img src="docs/screens/routing.png" width="300" alt="Routing" /> |

| Tunnel detail | Add tunnel | Tablet |
|:---:|:---:|:---:|
| <img src="docs/screens/tunnel-detail.png" width="300" alt="Tunnel detail" /> | <img src="docs/screens/add-tunnel.png" width="300" alt="Add tunnel" /> | <img src="docs/screens/tablet.png" width="300" alt="Tablet" /> |

| Themes | Plugins | Update |
|:---:|:---:|:---:|
| <img src="docs/screens/themes.png" width="300" alt="Themes" /> | <img src="docs/screens/plugins.png" width="300" alt="Routing plugins" /> | <img src="docs/screens/update-banner.png" width="300" alt="Update banner" /> |

## Install

1. Download `ui-release.apk` from the [latest release](https://github.com/Skeltx/Amnezia-MT/releases/latest).
2. Allow installation from unknown sources and open the APK.
3. Grant the VPN permission on first launch.

> Releases from **v34** on are signed with the stable key `ci/amnezia-mt-debug.jks`.
> If you have v31–v33 installed, uninstall it once; later updates install in place.

From **v47** the app checks for new releases itself and shows an “Amnezia MT update available”
banner on the main screen. Tapping it downloads the APK, compares its signature with the installed
app and opens the system installer. The “Install unknown apps” permission is requested once, and
Android still asks for confirmation — silent installs are impossible without root.
If the connection drops, tapping again resumes the download from where it stopped.

Requirements: Android **10 (API 29)+**, `arm64-v8a` / `armeabi-v7a` / `x86_64`.

## Routing in short

A rule is **target type** + **target** + **action**:

| Type | Example |
|---|---|
| Application | `com.android.chrome` |
| Domain | `example.org`, `*.example.org` |
| IP / CIDR | `10.0.0.0/8`, `1.1.1.1` |

Action: tunnel name, **Direct** or **Block**.

- one active tunnel and no rules → everything goes through it;
- two or more tunnels and no rules → default route is `Direct`, so a dead server cannot
  “break the internet”;
- explicit rules always win over the default route.

See [docs/ROUTING.md](docs/ROUTING.md) for details (in Russian).

## Profile badge

awgconfig.com names files `AWGWarpNN_xxxx.conf`, where characters **8–9** encode the
AmneziaWG profile. Amnezia MT reads them from the tunnel name and replaces the **M** glyph
with a coloured badge: `15` → Legacy 1.5 (slate), `20` → 2.0 (green), `30` → 3.0 (violet),
`31` → 3.1 (blue). For example, `AWGWarp31_k3f9.conf` shows **3.1**, and the detail screen
reads `AmneziaWG 3.1`. Colours match awgconfig.com; unknown names keep the normal **M** icon.

## Plugins

**Settings → Routing → Plugins.** A plugin is a JSON rule pack downloaded from GitHub; rule
packs do not ship in the APK. A separate built-in **Telegram WS** module is listed on the same
screen. On first open the app downloads the official
[plugins/plugins.json](plugins/plugins.json) catalog, so known plugins are already visible and
enabled. You can still add `owner/repo` or a `plugins.json` link and toggle a plugin on or off.
Tap a card to see the full description, tags, stats and every rule; packs tagged **Домен** also
list all their domains with a copy button, and outdated official packs refresh automatically.
The catalog contains **Russian Domens**, which routes Russian banks, government services and
sites directly, outside the VPN. Your own routing rules take precedence.

The built-in **Telegram WS** module is a local MTProto-over-WebSocket proxy based on the MIT
tg-ws-proxy project. Enable it, open its card and tap **Open in Telegram**: the app starts the
proxy on `127.0.0.1:1443` and offers to add it to Telegram. Only Telegram uses the proxy; other
apps are untouched. It runs in a foreground service and protects its outbound sockets from the
VPN TUN. Voice calls (UDP) may not work through the WebSocket proxy.

See [docs/PLUGINS.md](docs/PLUGINS.md) for the format and limitations (in Russian).

## Build

```bash
git clone --recurse-submodules https://github.com/Skeltx/Amnezia-MT.git
cd Amnezia-MT
./scripts/fetch-libbox.sh        # Windows: .\scripts\fetch-libbox.ps1
./gradlew :ui:assembleDebug
```

Requires JDK 17 and Android SDK 36. See [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Architecture

```
VpnService (SingBoxService)
└── sing-box-lx
    ├── TUN 172.19.0.1/30 (gvisor, DNS hijack)
    ├── endpoint tunnel_home  ── AmneziaWG 1.x/2.0/3.x
    ├── endpoint tunnel_work  ── AmneziaWG 1.x/2.0/3.x
    └── route: package / domain / ip_cidr → endpoint | direct | block
```

Details: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Status

Tested on an Android 15 emulator (API 35, x86_64): two endpoints at once, per-app routing,
domain rule after sniffing, clean shutdown, release build after R8.

Known limitations: no live handshake/statistics yet (“Connected” means the engine is running),
DNS is fixed to DoH `1.1.1.1`, universal APK without ABI splits, package rules may not work on
OEM ROMs where `getConnectionOwnerUid` throws.

## Licence

The fork is distributed under **GPL-3.0** because it embeds sing-box-lx. Original AmneziaWG
sources remain **Apache-2.0**; see [`LICENSE-APACHE-2.0`](LICENSE-APACHE-2.0) and [`NOTICE`](NOTICE).
