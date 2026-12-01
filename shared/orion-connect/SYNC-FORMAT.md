# Orion Connect sync format (Google Drive, v1)

Shared by Android, Windows and Linux. Reference implementation: `platforms/android/app/src/main/java/uk/community/orion/sync/` and `OrionSync.java`.

## Storage
- Google Drive **appDataFolder** only (scope `https://www.googleapis.com/auth/drive.appdata`). Files are invisible in the user's Drive UI.
- Each device writes only its own files: `orion-<category>-<deviceId>.json`. Readers merge all devices' files. `deviceId` matches `[A-Za-z0-9_-]{4,64}`.
- Categories: `tabs`, `settings`, `bookmarks`, `history`, `readinglist`. Never synced: Incognito, cookies, saved passwords, AI API keys.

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
| bookmarks, readinglist, history | first 24 hex chars of SHA-256(url) | the URL |
| settings | preference key | `b:true` / `i:3` / `s:text` |
| tabs | `session` | JSON below |

Synced setting keys: see `OrionSync.SETTING_KEYS` and prefixes `ai_mode_`, `ai_model_`, `menu_item_`. Desktop maps its own equivalents and ignores keys it does not know.

### Tabs session
```json
{"device":"<id>","name":"Pixel 9","time":1764633600000,
 "tabs":[{"url":"https://…","title":"…","active":true,"x":0,"y":1840,"form":{"#email":"me@example.com","INPUT|q|3":"search text"}}]}
```
- `x`/`y` are CSS pixels. `form` keys: `#id`, `TAG|name|index` or `@index` over `document.querySelectorAll('input,textarea,select')`; checkbox/radio values `1`/`0`.
- Form capture skips password, hidden, file and button inputs, `autocomplete` `cc-*`/`one-time-code`/`*-password`, and names that look like card, CVV, IBAN, sort code, account number, PIN or OTP.
- Hand-off: when a device resumes and another device's session `time` is newer than both its own last activity and the last session it offered, and less than 24 h old, it offers “Continue from <name>?”.
