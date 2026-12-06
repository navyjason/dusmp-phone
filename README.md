# DuOS for Islands and Adventure

DuOS is the DuSMP phone and chat mod for Minecraft 1.21.1 on NeoForge and Java 21. This repository contains the player and backend mod, the Velocity call plugin, the integrated Hats Renewed fork, and the handset artwork. The separate DuSMP Network Service stores phone numbers, conversations, gallery permissions and call membership.

Press **0** and right-click to open the phone. **DuSocial** handles DMs, groups, voice notes and calls across Islands and Adventure. **Camera** and **Gallery** share photos, **Quack** publishes posts, and **Hats** lets players wear and customize their collection. Press **T** for Global and Team chat or **/** for commands. [Player guide](release/player.md) · [Home screen](verification/handset-1.9.1/home.png)

DuOS 1.14.3 reduces the work that Hats performs on the server thread during world saves. It reuses unchanged entity hat records with the DuSMP Fast Async World Save integration and narrows which hats the server looks up when a player joins. Existing worlds keep their hats and use the same save format.

DuOS 1.14.2 adds **Edit information** to your own ID. It opens the existing DuCard character editor, which validates and saves the character data. Confirm the character in DuCard to publish the changes. Shared contact cards remain view-only.

In DuOS 1.14.1, the sprite beside your Gallery photo plays a different pixel animation each time you enter Home. In the ID app, choose a Gallery photo as the blurred background for your portrait. The same background appears when you show the card to someone else.

## Build

In DuOS 1.13.0, Paybro uses your handset colours and opens directly to your shared wallet. Contacts can be added by display name and show the holder’s published digital ID. Players can choose card colours and present their own ID to a nearby player. Players can use their Discord display name on DuSMP or their three-digit phone number to receive a payment. Both servers use one balance and payment history per player. Paybro has Send and Activity below the balance card and Profile in the top-right corner. Activity scrolls through transfer and DuCommerce purchase receipts. The ID app displays the player's own DuCard. The ID flips to show the back and supports optional details and sticker decorations. Quack tags reach the phone and the tagged player’s linked Discord account.

On Minecraft 1.21.1, the minimum versions for the economy and ID integrations are DuCurrency 1.4.1, DuCommerce 1.1.0 and DuCard 1.0.1. The handset accepts newer versions of each mod. Operators must configure the shared bank and the matching Network Service before opening Paybro. [Operator guide](release/server.md)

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
