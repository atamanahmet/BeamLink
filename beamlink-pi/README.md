# beamlink-pi

A receive only [BeamLink](../README.md) peer for a Raspberry Pi Zero that works as a music deck. Send an album from the desktop or phone app and it lands in the Pi's music folder.

It is written in Go with the standard library only, including the WebSocket client. It is one static binary with no database and no Java.

## Why it exists

The other BeamLink peers run on a PC or a phone. The music deck is a Pi Zero with one slow core, no screen for file transfers and only an SD card for storage. It needs a much smaller peer that does one job: get music and animations onto the deck.

## Why it is stricter than the other peers

BeamLink moves any file. This peer is for a single purpose device, so it chooses to be narrow. These rules belong to the deck, BeamLink itself is unchanged.

| Rule | Reason |
|---|---|
| Music and animations by default | The deck can do nothing with other files, they would only fill the card. [You can change this](#accepting-more-file-types) |
| Albums keep cover art and notes | They belong to the music |
| All files or none | The player should never show half an album |
| Receive only, no delete from BeamLink | Files are managed on the Pi by its admin |

## What it does

- Joins the Nexus like any other device and waits for admin approval. The Nexus is pinned by its TLS fingerprint.
- Receives files, batches and folders over the BeamLink protocol.
- Keeps music and animations, and the cover art and notes that belong to them. Other files are not stored.
- An album shows up only when every file has arrived. A broken transfer leaves nothing behind.
- Continues a transfer after a reboot or a power cut.
- Stays quiet when the Nexus is gone: a few retries, then one per hour, and it wakes when the Nexus announces itself.

## Design notes

- **One record per transfer.** It is written once. The partial files are the progress, so no chunk causes an extra write to the SD card.
- **Rewind after a restart.** The card is synced every 8 MiB and the last 16 MiB of a partial file is sent again, so bytes that were never verified are not kept.
- **No changes to BeamLink.** Resume uses the calls the Java sender already answers.
- **Layers.** `domain` holds the rules and does no I/O, `app` holds the use cases, `adapters` and `server` do the I/O.

The full contract is in [docs/protocol.md](docs/protocol.md).

## Build and install

Build on a PC with Go 1.27:

```bash
GOOS=linux GOARCH=arm GOARM=6 CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o dist/beamlink-pi ./cmd/beamlink-pi
```

On the Pi, join once as the user that owns the music folder:

```bash
sudo install beamlink-pi /usr/local/bin/
beamlink-pi join -name deck <nexus address>:<port> <nexus fingerprint>
```

Approve the device in the Nexus, then start the service:

```bash
sudo cp "beamlink-pi@.service" /etc/systemd/system/
sudo systemctl enable --now "beamlink-pi@$USER"
journalctl -u "beamlink-pi@$USER" -f
```

`join` takes `-port`, `-music` and `-animations`. Run it again when the Nexus address, port or fingerprint changes, then restart the service. The defaults are `~/Music` and `~/Animations`, and both must be on the same filesystem.

## Accepting more file types

By default the peer takes:

| Kind | Extensions |
|---|---|
| Music | flac, mp3, m4a, aac, ogg, opus, wav, aif, aiff |
| Animations | gif, json, lottie, apng, mp4, webm |
| With an album or animation | jpg, jpeg, png, webp. Albums also keep cue, lrc, m3u, m3u8, log, txt, nfo, pdf |

To widen it, write one line in `/etc/beamlink-pi.conf` and restart the service:

```bash
# more types
BEAMLINK_PI_OPTIONS=-allow zip,iso

# or no type limit at all
BEAMLINK_PI_OPTIONS=-allow-all
```

The extra files land in the music folder, or stay with their animation. Without the service, pass the same options to `beamlink-pi serve`. Hidden files are never stored.

## Tests

```bash
go test ./...
```

The tests run the receive port against real files and cover restart, failure and refusal cases, and the join flow against a stand in Nexus.

## Status

Early. The tests pass, but it has not been run against a real Nexus or on a Pi yet, so there are no speed numbers.
