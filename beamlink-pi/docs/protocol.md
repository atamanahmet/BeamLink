# beamlink-pi protocol

How a receive only BeamLink peer talks to the Nexus and to senders. Written against the Java code. Where it says "Pi rule", the behaviour is a choice of this peer and not something BeamLink requires.

## 1. Scope

- Receives single files, batches and folders. Never sends files.
- Accepts music and animations. The user can widen this, see section 7.
- A transfer is all or nothing. A broken one is deleted and reported failed, the user sends it again.
- The one exception is a restart or power cut of the Pi, which is resumed.
- No BeamLink code changes are needed.

## 2. Identity and stored state

| Item | Form |
|---|---|
| Device key | EC P-256. Public key is base64 X.509 SPKI. Signatures are SHA256withECDSA, DER, base64 |
| TLS certificate | Self signed EC. Fingerprint is SHA-256 of the certificate DER, 64 lowercase hex |
| Nexus | Address and TLS fingerprint, given by the user |
| From the Nexus | `deviceId`, `publicId`, `authToken`, `publicToken`, `nexusPublicKey`, approved name |

State is kept in JSON files, mode 0600, replaced in one step. Unfinished transfers are kept on disk, see section 7.

Every outgoing TLS connection is pinned by leaf fingerprint. There is no CA and no host name check.

A change of Nexus address, port or fingerprint is made on the Pi by running `join` again.

## 3. Joining

All three calls are JSON over TLS to the Nexus.

### Register

`POST /api/devices/register`

Body: `deviceName`, `ipAddress`, `publicKey`, `tlsFingerprint`, `tlsPort`, `signature`.

`ipAddress` must equal the source address the Nexus sees, else 403 `access_denied`.

Signed text:

```
beamlink-register-v1
{publicKey}
{tlsFingerprint}
{tlsPort}
```

Reply: `{"deviceId":"uuid","interval":15}`.

### Challenge

`POST /api/devices/challenge` with `{"deviceId":"uuid"}`.

Reply: `{"challenge":"...","expiresIn":60}`. A challenge works once.

### Token

`POST /api/devices/token`

Body: `deviceId`, `challenge`, `signature`, `tlsFingerprint`, `tlsPort`, `nexusLeafSha256`.

Signed text:

```
beamlink-token-v2
{deviceId}
{challenge}
{tlsFingerprint}
{tlsPort}
{nexusLeafSha256}
```

Reply when approved: `deviceId`, `approvedName`, `authToken`, `publicToken`, `publicId`, `state`, `nexusPublicKey`.

Errors are `{"error":"...","interval":n}`.

| Status, error | Action |
|---|---|
| 400 `authorization_pending` | Wait `interval`, poll again. The admin has not approved yet |
| 400 or 429 `slow_down` | Add 5 s to the wait, at most 60 s |
| 401 `invalid_grant` | New challenge once, then stop |
| 403 `access_denied` | Stop. The device was rejected or removed |
| 5xx or no answer | Back off, at most 30 s |

Polling for approval happens only while `join` runs.

### Token refresh

Defaults are 90 days for `authToken` and 30 days for `publicToken`. The Nexus admin can change them.

Pi rule: read `exp` from the stored tokens. When one has less than 7 days left, run challenge and token again. Check on each connect and with one timer set for that moment. No daily calls.

## 4. Staying online

`wss://<nexus>/ws/devices` with header `X-Auth-Token: <authToken>`. 401 or 403 on the handshake means the login is lost: try one token refresh. If that fails, go silent.

Messages from the Pi:

| Message | When |
|---|---|
| `{"type":"STATUS_UPDATE","payload":{"ipAddress":"..","peerVersion":9223372036854775807}}` | On open |
| `{"type":"HEARTBEAT","payload":{"peerVersion":9223372036854775807}}` | Every 15 s. The Nexus closes a device that is silent for 35 s |

The largest `peerVersion` tells the Nexus that the Pi keeps no peer list. The Nexus may still push messages (`PEER_LIST_UPDATE`, `DEVICE_JOINED`, `DEVICE_OFFLINE`, `RENAME_PUSH`). The Pi reads and ignores them.

Pi rule: send a WebSocket ping with each heartbeat and drop the connection when no pong arrives for 45 s. Without this a Nexus that vanished is not noticed for a long time. Answer server pings with a pong.

### Silent mode

Pi rule: when the connection is lost, try again after 5, 10, 30, 60 and 120 s. Then go silent and try once an hour.

The Pi wakes and starts the five tries again when:

- the Nexus announces itself over mDNS. The Nexus registers `_beamlink._tcp.local.` when it starts. The Pi only listens on `224.0.0.251:5353` and reacts to a response packet that holds that name. It sends nothing.
- a peer opens a connection to the Pi
- the service is restarted

A wake resets the count, so the next try is 5 s later.

A Nexus machine that wakes from sleep may not announce again. The hourly try covers that case.

## 5. Receive server

HTTPS on the registered `tlsPort`. HTTP/1.1 only.

### Checks on every `/api/transfers` request

1. Source address is private IPv4, link local or loopback.
2. Headers `X-Public-Token` and `X-Public-Id` are present.
3. The token is an RS256 JWT signed with `nexusPublicKey` (base64 SPKI), issuer `beamlink-nexus`, not expired, claim `type` is `DEVICE_PUBLIC`, subject is a device UUID.
4. Claim `publicId` equals `X-Public-Id`.
5. The subject is the sender of the transfer named in the request.

Failures answer 401 (token) or 403 (wrong party).

### Extra checks on a new receive

- `sourceDeviceId` equals the token subject.
- The sender is listed. `GET https://<nexus>/api/nexus/peers` with `X-Auth-Token: <publicToken>` answers `{"peers":[{"id","ipAddress","tlsPort","tlsFingerprint",...}],"version":n}`. If the list cannot be read, refuse. The entry is kept with the transfer, it is needed to call the sender back.
- No id is reused, else 409 `TRANSFER_ID_TAKEN`.
- `fileSize` is zero or more, else 400 `INVALID_FILE_SIZE`.
- Free disk minus the size stays above the reserve, else 507 `INSUFFICIENT_DISK`.
- Names and paths pass the rules in section 7, and at least one file is of a wanted type, else 415 `FILE_TYPE_NOT_ALLOWED`.
- At most 2000 files.

The Java sender shows a refusal only as a general transfer failure. The reason is in the Pi log.

### Routes

| Route | Body | Reply |
|---|---|---|
| `POST /api/transfers/receive` | `transferId`, `sourceDeviceId`, `fileName`, `fileSize` | 200 |
| `POST /api/transfers/receive-batch` | `batchTransferId`, `dispatchId`, `sourceDeviceId`, `totalFiles`, `totalSize`, `files[]` of `transferId`, `fileName`, `fileSize` | 200 |
| `POST /api/transfers/receive-directory` | `directoryTransferId`, `dispatchId`, `sourceDeviceId`, `directoryName`, `totalFiles`, `totalSize`, `emptyDirectories`, `files[]` of `transferId`, `fileName`, `relativePath`, `fileSize` | 200. Empty folders are not created |
| `PATCH /api/transfers/{id}/chunk` | raw bytes | `{"confirmedOffset":n,"complete":bool}` |
| `GET /api/transfers/{id}/offset` | | `{"confirmedOffset":n}` |
| `DELETE /api/transfers/{id}/cancel-notify` | | 200 |
| `POST /api/transfers/{id}/expire-notify` | | 200 |
| `POST /api/transfers/{id}/fail-notify` | `{"reason":".."}` | 200 |
| `POST /api/transfers/{id}/pause-notify` | `{"pausedBy":"..","reason":".."}` | 200 |
| `POST /api/transfers/{id}/resume-notify` | | 200 |

Errors are `application/problem+json` with `type`, `title`, `status`, `detail` and `code`.

## 6. Chunks

Headers: `Content-Range: bytes <start>-<end>/<total>` and `X-Chunk-SHA256: <hex>`. The Java sender uses 524288 byte chunks by default and allows up to 8 MiB. It sends one chunk at a time and waits for the reply.

`expected` is the number of bytes already confirmed.

| Case | Reply |
|---|---|
| `start` equals `expected` | Write, check the hash, move `expected` forward |
| The chunk ends at or before `expected` | 200 with the current offset. It is a retry after a lost reply |
| Any other `start` | 409 `OFFSET_MISMATCH` with field `expectedOffset` |
| Length above 8 MiB or past the end of the file | 400 `INVALID_CHUNK_LENGTH` |
| Hash header missing | 400 `MISSING_CHUNK_SHA256` |
| The file is already being written | 409 `RECEIVE_IN_PROGRESS`, the sender retries |
| Body cut off | 400 `CHUNK_INTERRUPTED`, nothing is kept of it |
| Hash wrong | 422 `CHUNK_CHECKSUM_MISMATCH`. The sender retries, the transfer is not failed |
| Unknown transfer | 404 `SESSION_NOT_FOUND`. The sender marks it failed |
| No room | 507 `INSUFFICIENT_DISK`, then fail the file (section 8) |

The chunk is streamed to disk while it is hashed. `expected` moves only after the hash matches. Bytes past `expected` are cut off.

Pi rule: ids of finished files stay in memory for 10 minutes, so a repeated last chunk gets `complete: true` and not 404.

## 7. Files

### Types

| Kind | Extensions |
|---|---|
| Music | flac, mp3, m4a, aac, ogg, opus, wav, aif, aiff |
| Animation | gif, json, lottie, apng, mp4, webm |
| Picture | jpg, jpeg, png, webp |
| Notes | cue, lrc, m3u, m3u8, log, txt, nfo, pdf |

- A folder with music is an album. Music, pictures, notes and animations in it go to the music folder.
- A folder without music and with an animation goes to the animation folder, with its pictures.
- Loose files are placed one by one. Pictures and notes are kept only when music is in the same request.
- Every other file, hidden files included, is received, checked and thrown away, so the rest of the folder can arrive.
- A request with no music and no animation is refused.
- `serve -allow zip,iso` accepts more extensions and `serve -allow-all` accepts every type. Those files go to the music folder, or stay with their animation. Hidden files are never stored.

A GIF next to music is treated as album art.

### On disk

Unfinished transfers live in `<music folder>/.beamlink-partial/<transfer id>/`:

| File | Meaning |
|---|---|
| `record.json` | Sender and file list. Written once, at registration |
| `<file id>.part` | A file in progress. No preallocation |
| `<file id>.done` | A complete file, synced |
| `publishing` | All files are complete and are being moved |

- Files move into the music or animation folder only when the whole transfer is complete. A folder keeps its structure.
- A taken name gets ` (2)`, ` (3)` and so on, nothing is overwritten.
- The animation folder must be on the same filesystem as the music folder.
- A name or path segment is refused when it is blank, `.` or `..`, longer than 255 bytes, contains `/`, `\`, `:` or a control character, or ends with a dot or space. A folder name may not start with a dot. Transfer ids must be UUIDs.

### Restart and power cut

Nothing is written per chunk except the data. A part file is synced each time another 8 MiB is complete.

On start the Pi reads the records:

1. A transfer marked `publishing` is moved into place.
2. For each part file the confirmed offset is its length minus 16 MiB, at least 0. This drops bytes that may not be on the card or were never verified.
3. Every 30 s, for at most 10 minutes, the Pi calls `POST /api/transfers/{id}/resume-notify` on the sender for each file, until a chunk arrives. The Java sender then asks for the offset and continues.
4. 409 on a resume call for an unfinished file means the sender gave up, and the transfer fails.

## 8. Failure

One rule: a broken transfer is deleted and reported as failed, as a whole. The sender then cannot resume it. A transfer is a single file, a batch or a folder.

| Trigger | Note |
|---|---|
| `pause-notify`, `cancel-notify`, `expire-notify`, `fail-notify` | On any one file of the transfer |
| No bytes for 60 s | Counted for the whole transfer, so queued files do not expire while another one moves |
| Restart and no chunk within 10 minutes | |
| Disk full or write error | |

A wrong chunk (bad hash, wrong offset, cut off body) is not a failure, the sender tries again.

Steps:

1. Answer the request that triggered it.
2. Delete the whole transfer folder.
3. Call the sender once for each unfinished file: `POST https://<sender ip>:<tlsPort>/api/transfers/{id}/fail-notify`, headers `X-Public-Token` and `X-Public-Id`, body `{"reason":"..."}`. Pinned by the sender's `tlsFingerprint`. Files not started go first, started ones last.

Files the sender already saw as complete stay marked complete on the sender, although the Pi deleted them.

In the Java peer `fail-notify` fails a transfer that is active, paused or pending. If the call does not arrive, the sender's next resume gets 404 `SESSION_NOT_FOUND` and it marks the transfer failed.

## 9. Not verified

- Nothing was run against a real Nexus, a real sender or a Pi.
- The Nexus as a sender: its resume code matches the peer. Its own peer token is made once and not renewed, so after it expires (30 days by default) receivers answer 401 to the Nexus. This is in BeamLink, not in the Pi.
- Resume after a restart was checked by reading the Java code, and by tests against this peer only.
- mDNS wake up on real hardware. Wi-Fi power saving can drop multicast.
- Speed on a Pi Zero.
