# OrionX feature parity (Android reference)

Android is the reference for behaviour and design. Windows (WinUI 3, C#) and Linux (GTK4/libadwaita, C++) get the same features, written natively; no shared binary.

## AI assistant (all platforms)
| Area | Behaviour |
|---|---|
| Providers | Anthropic (Claude), OpenAI (GPT), Google (Gemini). Direct HTTPS to `api.anthropic.com/v1/`, `api.openai.com/v1/`, `generativelanguage.googleapis.com/v1beta/` only. No redirects, 1 MB response cap, no Orion server. |
| Key | User's own key. Stored in the OS secret store (Windows DPAPI/Credential Locker, Linux libsecret). Never logged; scrubbed from errors. |
| Verify | Key is verified by listing models. The AI button is shown only after verification. |
| Models | Dropdown filled from the provider's model list; manual entry fallback. |
| Button | Small floating round Orion logo with "AI" centred; draggable; position remembered; hidden in Incognito/private windows. Tap opens a side/bottom chat panel; page stays usable. |
| Agent loop | Max 10 steps. Tools: browser_info, tabs, navigate, back, forward, reload, page_text, scroll, click, type. |
| Permissions | Per tool: Ask every time / Block / Always allow, plus an "All actions" row. Always allow shows a warning. Ask shows Allow once / Deny with the action detail. |
| Safety | Page-derived results wrapped as untrusted data; system prompt forbids following page instructions; first-use consent per provider; private browsing excluded; Stop button; banner while running. |

## Mapping
| Piece | Windows | Linux |
|---|---|---|
| Agent + providers | `Orion/Services/OrionAssistant.cs` (HttpClient, allowlist) | `app/src/ai/orion_assistant.cpp` (libsoup3) |
| Key store | `PasswordVault`/DPAPI | libsecret (existing `platform/libsecret`) |
| Browser tools | tab/engine view-model (WebKit/CEF scripting) | `OrionWebkitWebview` JS + actions |
| Floating button + panel | WinUI overlay in main window | GtkOverlay + AdwBottomSheet/side panel |
| Settings | Settings page "AI assistant" | AdwPreferencesDialog page |

## Verification status
Android: CI-built, device-untested. Windows/Linux: not buildable on free CI (needs vendored WebKit/CEF); code must be reviewed and built on a real machine before release.
