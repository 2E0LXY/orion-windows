# Orion Connect sync format (Google Drive, v1)

Shared by Android, Windows and Linux. Reference implementation: `platforms/android/app/src/main/java/uk/community/orion/sync/` and `OrionSync.java`.

## Storage
- Google Drive **appDataFolder** only (scope `https://www.googleapis.com/auth/drive.appdata`). Files are invisible in the user's Drive UI.
- Each device writes only its own files: `orion-<category>-<deviceId>.json`. Readers merge all devices' files. `deviceId` matches `[A-Za-z0-9_-]{4,64}`.
- Categories: `tabs`, `settings`, `bookmarks`, `history`, `readinglist`, `cookies` (each opt-in, default off). Bookmark folders travel in a second file category, `bookmarktree`, switched on and off by the same Bookmarks setting (see below). Never synced: Incognito/private sessions, saved passwords, AI API keys.

## Account key — `orion-key.json`
```json
{"v":2,"iter":310000,"salt":"<b64 32 bytes>","wrapped":"<sealed>"}
```
- KEK = PBKDF2-HMAC-SHA256(passphrase, salt, iter, 256 bits). `wrapped` = seal(KEK, aad `orion-key`, 32-byte data key).
- If several key files exist, the one with the oldest `createdTime` (tie: lowest file id) wins. A legacy `{"v":1,"key":"<b64>"}` file is upgraded to v2 in place.
- Wrong passphrase = GCM authentication failure.

## Sealing
`seal(key, aad, plain)` = base64(no padding)( nonce[12] ‖ AES-256-GCM(key, nonce, aad, plain) incl. 16-byte tag ). AAD for records is `<category>|<recordId>`.

## Device file
```json
{"v":1,"category":"bookmarks","device":"<deviceId>","records":{"<id>":{"l":<lamport>,"p":"<sealed payload>"},"<id2>":{"l":5,"d":true}}}
```
- Max 2 MiB per file. Reject files whose `device` differs from the name.
- Merge rule: higher `l` wins; equal `l` → higher deviceId (byte order) wins. `d:true` is a tombstone.
- A device bumps `l` to max(seen)+1 for every record it changes or deletes.

## Payloads
| Category | Record id | Payload (plaintext before sealing) |
|---|---|---|
| bookmarks (legacy flat list), readinglist, history | first 24 hex chars of SHA-256(url) | the URL |
| bookmarktree | node id (24 hex chars; migrated bookmarks reuse SHA-256(url)) | JSON, see “Bookmark tree” |
| settings | preference key | `b:true` / `i:3` / `s:text` |
| tabs | `session` | JSON below |
| cookies | first 24 hex of SHA-256(host) | `{"host":"example.com","c":[{"n":"sid","v":"…","e":<expiry ms, optional>,"h":<httpOnly, optional>}]}` |

Synced setting keys: see `OrionSync.SETTING_KEYS` and prefixes `ai_mode_`, `ai_model_`, `menu_item_`. Desktop maps its own equivalents and ignores keys it does not know.

### Bookmark tree (`bookmarktree`)
Folders, titles and order for bookmarks. It is a separate category so that clients which only know the flat `bookmarks` list keep working unchanged: they never read `bookmarktree` files, and they still receive every bookmark URL (folders flattened away) through the legacy `bookmarks` category, which new clients keep writing.
```json
{"k":"b","u":"https://example.com/","t":"Example","p":"<parent folder id>","o":3,"a":1764633600000}
{"k":"f","t":"Work","o":1,"a":1764633600000}
```
| Field | Meaning |
|---|---|
| `k` | `b` bookmark (default) or `f` folder |
| `u` | URL, bookmarks only, http or https |
| `t` | title (folders: name) |
| `p` | parent folder id; absent = root folder "Mobile bookmarks" (the root itself has no record) |
| `o` | order index among siblings (manual order; ties break by `a`, then id) |
| `a` | time added, ms since epoch |

- Record id: node id. Bookmarks migrated from the flat list use the legacy id, first 24 hex of SHA-256(url), so two devices that migrate independently converge on the same records. New nodes use 24 random hex chars.
- **Unknown fields are preserved**: a client must keep any other keys it finds in a payload and write them back unchanged when it edits or re-publishes the record.
- Deleting a bookmark or a folder writes tombstones (`d:true`) exactly as for other categories. Deleting a folder tombstones the folder and everything inside it.
- Readers repair bad data: a `p` that names a missing or non-folder record, or that would create a loop (two devices moved folders into each other), is treated as the root.
- A bare URL payload (the legacy form) read in this category is a bookmark in the root.
- Legacy interplay: after merging `bookmarktree`, a new client merges the legacy `bookmarks` list. A URL present only there (added by an old client) is added to the root folder. A bookmark whose URL is missing from the merged legacy list (an old client deleted it and its tombstone won) is removed. Folders have no legacy record.
- Never synced: Incognito bookmarks do not exist; Incognito tabs are never bookmarked.

### Tabs session
```json
{"device":"<id>","name":"Pixel 9","time":1764633600000,
 "tabs":[{"url":"https://…","title":"…","active":true,"x":0,"y":1840,"form":{"#email":"me@example.com","INPUT|q|3":"search text"}}]}
```
- `x`/`y` are CSS pixels. `form` keys: `#id`, `TAG|name|index` or `@index` over `document.querySelectorAll('input,textarea,select')`; checkbox/radio values `1`/`0`.
- Form capture skips password, hidden, file and button inputs, `autocomplete` `cc-*`/`one-time-code`/`*-password`, and names that look like card, CVV, IBAN, sort code, account number, PIN or OTP.
- Hand-off: when a device resumes and another device's session `time` is newer than both its own last activity and the last session it offered, and less than 24 h old, it offers “Continue from <name>?”.

### Cookies
- Opt-in only. One record per https host the device has open, bookmarked or in history (max 200 hosts, 16 KB of name+value per host). No tombstones; evicted hosts are just no longer published.
- Android can only read `name=value` for a URL (no attributes), so it publishes without `e`/`h` and restores every cookie host-only with `Path=/; Secure; SameSite=Lax`, as a session cookie unless `e` is known, and HttpOnly unless `h` is false or the name does not look like a session/auth token.
- Desktop (CEF) should publish `e` and `h` when known and honour them on restore; never restore onto a non-https host; skip names/values that are not valid cookie tokens or contain `;`, CR or LF.

### AI conversation (`ai`)
- One record per device, id `conversation`, payload `{"device","name","time","text"}`; `text` is the last ≤20 000 characters of the transcript (`You: …` / `Assistant: …` blocks). Never includes API keys or provider credentials.
- A device offers "Continue AI conversation from <name>?" when another device's `time` is newer than its own last conversation upload and the last one it offered. Continuing loads the text as context for the next request.

### Downloads (`downloads`)
- Record id = first 24 hex of SHA-256(url); payload `{"url","name","time","size"}`. Max 100, no tombstones.
- Only https URLs whose path/query contain none of: `x-amz-`, `signature`, `sig=`, `token`, `expires=`, `key=`, `auth`, `session`, `sas=`, `se=`, `sp=`, `credential`, `policy=`, `hmac`, `jwt`. Receivers re-check and show them as "From your other device" with a Download button; nothing downloads automatically.

### Hand-off preview
- "Continue from <device>?" lists every tab (active one marked) with tick boxes, all ticked; "Open selected" or "Dismiss".
