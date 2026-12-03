# DuOS for Islands and Adventure

DuOS is the DuSMP phone and chat mod for Minecraft 1.21.1 on NeoForge and Java 21. This repository contains the player and backend mod, the Velocity call plugin, the integrated Hats Renewed fork, and the handset artwork. The separate DuSMP Network Service stores phone numbers, conversations, gallery permissions and call membership.

Press **0** and right-click to open the phone. **DuSocial** handles DMs, groups, voice notes and calls across Islands and Adventure. **Camera** and **Gallery** share photos, **Quack** publishes posts, and **Hats** lets players wear and customize their collection. Press **T** for Global and Team chat or **/** for commands. [Player guide](release/player.md) · [Home screen](verification/handset-1.9.1/home.png)

## Build

DuOS 1.10.1 adds Paybro payments and nearby DuCommerce offers, plus the ID app
with the player's own DuCard portrait and fields. Paybro has its own password,
server balances, activity and copyable receipts. Its balance card uses the
DuCurrency coin; the balance overlay above the hunger bar has been removed in
DuCurrency 1.4.1. Paybro and ID follow Minecraft's selected language, with English
and Portuguese translations. The Hats handset screens also fit compact layouts.

Install DuCurrency 1.4.1, DuCommerce 1.1.0 and DuCard 1.0.1 on client and server
to enable these integrations. The existing phone, voice and camera dependencies
remain required as documented below.

Install a Java 21 JDK. From the repository root run `./gradlew build` on Linux or macOS, or the following on Windows.

```powershell
.\gradlew.bat build
```

Gradle downloads the development dependencies and builds the NeoForge handset and Velocity call plugin into `build/libs/`. The mod version is in `VERSION`, and the call plugin version is in `release/CALLS_VERSION`.

| Path | Contents |
| --- | --- |
| `src/main/` | Phone screens, chat HUD, rendering assets and NeoForge backend |
| `src/proxy/` | Cross-server call integration for Velocity and Plasmo Groups |
| `hats-fork/` | Bundled Hats Renewed sources, models and upstream notices |
| `art/` | Editable Blockbench handset model and preview |
| `src/uiSmoke/`, `src/voiceTest/`, `verification/` | Client checks, voice checks and packaging tools |

The loopback handset integration fixture expects the companion `dusmp-network-service` checkout beside this repository. For a full DuSMP distribution, build the matching `dusmp-network-chat` relay in a sibling checkout, then run `python verification/package_release.py` with Python 3.11 or later. [Operator guide](release/server.md)

## Credits

DuSMP supplies the handset artwork, screens and messaging implementation. The camera integrates Camerapture. Calls use Plasmo Voice and its Groups add-on. The bundled Hats Renewed sources carry their upstream license and notices. [Third-party notices](third-party) · [Hats fork and credits](third-party/hats-renewed/SOURCES.md) · [Sound credits](release/audio.md)
