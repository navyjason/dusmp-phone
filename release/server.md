# DuOS operator installation

## Paybro and identity integrations — 1.10.1

Use DuCurrency 1.4.1, DuCommerce 1.1.0 and DuCard 1.0.1 on the backend and
matching clients. These integrations run on the Minecraft server thread and
do not require a Network Service change. Paybro credentials and its account
directory are stored in the world separately from handset preferences.
Existing Currency balances and Commerce inventories retain their save formats.
DuCurrency's player commands and hunger-bar overlay are removed; the existing
administrative item remains available. Transfers and purchases use the same
bank API and are recorded in the persistent Currency ledger.

The `neoforge` directory is for Islands and Adventure on Minecraft 1.21.1 and Java 21. The mod is built against NeoForge 21.1.248. Both DuSMP backends run 21.1.249. The `velocity` directory is for the shared proxy.

For a first installation, upgrade the Network Service before Velocity. Then roll both backends and update the shared player profile. A proxy already running phone calls 0.1.0-rc.2 and Network Chat 1.2.3 can stay online through the handset upgrade. Preserve existing configuration and state directories.

## Islands and Adventure

1. During the backend restart, move the older DuSMP Phone jar and any standalone `HatsRenewed-21.1.3-mc1.21.1-neoforge.jar` out of each backend’s `mods`. DuOS includes the Hats Renewed fork under the existing `hats` mod ID and version. Keep Architectury API 13.x, the current Hats configuration, the world’s `data/hats_save.dat` and DuSMP Sync data. For rollback, stop the backend and restore the previous jar set. Restore standalone Hats only if that earlier handset required it.
2. Copy the three jars in `neoforge/mods` into each backend's `mods` once. The phone requires the included Camerapture and Plasmo Voice versions. Disable Slate Chat and Simple Voice Chat on the two target backends. Keep Slate Teams and its dependencies, the existing cross-network Global relay and Slate data.
3. The phone reads the existing backend credentials from `config/dusmp-network-service.properties`. Keep that file and the existing Network Service state, media directory and database.
4. On each backend, set `default_distance = 32` in `[voice.proximity]` in `config/plasmovoice/server/config.toml`. Keep `distances = [8, 16, 32]` so players can choose a shorter range. After changing a running server, run `vreload` in that backend's console. Velocity forwards voice and has no proximity range setting. [Plasmo server commands](https://plasmovoice.com/docs/server/commands/)

A player joining with the standard distance starts at 32 blocks. Plasmo keeps a saved personal distance. It also retains the active range for anyone connected during `vreload`, so a player who was speaking at 16 can use Plasmo's distance control to switch to 32.

## Velocity

During the proxy restart, replace the previous phone calls and DuSMP Network Chat jars and install the four jars in `velocity/plugins` into Velocity's `plugins` directory. Keep one copy of each plugin ID and the existing plugin data directories. The call plugin uses the Network Chat plugin's existing service configuration and the configured Plasmo forwarding secret shared with both backends.

## Network Service and verification

Use the DuSMP Network Service with confirmed Global admission and the existing Global Discord relay. Network Chat 1.2.3 acknowledges the signed message after service acceptance and restores interrupted deliveries. The RC's Quack channel ID is `1577428848025407588`. The operator directory contains the game and proxy jars. The service is deployed through the existing DuSMP Network Service workflow.

DuOS **1.9.2** uses the Network Service identity directory for player names, including offline contacts. Install the matching service before updating the player profile.

DuOS **1.9.1** adds the authenticated `recipients` read and allows the existing `dm` action to take the UUID of an online player. Update the Network Service before distributing the new client. The directory uses the existing phone presence and contacts tables on Islands and Adventure. The game server channel and Velocity plugins remain compatible.

For **DuOS 1.9.0**, deploy the Network Service with the Home photo selector before updating the player profile. The handset requests a single thumbnail through the authenticated `open` action with `homePhoto=true`. The service reads the requesting player's existing gallery index and stored thumbnails. This upgrade reuses the 1.8.0 database schema and proxy plugins.

To check the upgrade, use a test player with at least two saved photos. Open the handset, enter an app, then return to Home. The photo should stay the same. Close and reopen the handset from the world and check that a different photo appears. An empty gallery shows the Gallery icon. The selected player pose is saved in that Minecraft client profile.

DuOS 1.4.0 uses the Network Service's message-edit and Quack search and contact actions. Deploy the service with `phone_stories.py` and SQLite FTS5 support. Back up the database before startup. Migration 6 indexes existing captions, authors and hashtags. The 1.4.0 client uses the same game and proxy channels as 1.3.0.

DuOS 1.5.0 adds message reactions and migration 7. Include the service’s `data/standard_emoji.tsv` when deploying the reaction modules. The bridge bot needs **View Channel**, **Read Message History** and **Add Reactions** in the linked Global channel. The service records reactions to existing mapped messages and queues outgoing changes if Discord is unavailable. The reaction update uses the existing handset network channels. [Discord reaction permissions](https://docs.discord.com/developers/resources/message#create-reaction)

DuOS 1.8.0 uses the existing post and comment service. The bridge names new Discord photo embeds **Quack**. Phone and post data, the existing channel setting and the Minecraft network protocol carry forward.

DuOS 1.7.0 updates the client chat and camera. A server already running the 1.6.0 service and existing DuSMP death relay can use the updated client without a server upgrade.

DuOS 1.6.0 adds Quack comment storage, voice clip durations and participant availability for calls. Upgrade the Network Service before distributing the handset. Existing posts and voice clips remain available. Comments stay on the two Minecraft servers.

The DuOS Network Service supports `POST /v1/phone/poll` for simultaneous watched reads. Each backend can group up to 12 players' polls per request. The service checks each player's current conversation access independently. The older individual request route remains available during rolling upgrades.
 
Team access requires `phone-team-reader.json` in the service state directory. Set `realm` to the same realm as Slate Sync, and configure `host`, `port`, `database`, `user` and `password` for its MariaDB. Grant the reader only SELECT on `ds_shared_teams` and restrict the file to the service account. If the team reader is unavailable, the service denies Team history and Team-only media. Global, phone messages and independently saved media remain available.

After startup, check that the loaded DuOS version matches the handset jar in your bundle, the call plugin reports 0.1.0-rc.2, and Network Chat reports 1.2.3. Open Global on one backend, place a call to a player on the other, and open the gallery from both the camera and handset. The included `SHA256SUMS.txt` covers the operator files. Upstream source and license information is in `third-party`.
