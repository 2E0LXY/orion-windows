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

## Linux status (claude/desktop-builds)
- `platforms/linux/app/src/ai/`: `orion_assistant` (providers, agent loop, model list), `ai_key_store` (libsecret), `ai_ui` (floating button, chat panel, settings window), `ai_webkit_bridge` (browser tools on the current WebKitWebView).
- Wired into `main_window` (overlay + create/destroy) and `app/CMakeLists.txt` (json-glib, libsoup3).
- Compiled standalone against GTK 4.14 / libsoup 3.4 / json-glib / libsecret; allowlist and scrub checks run. NOT built inside the full app (needs WebKit + GTK 4.18 + libadwaita 1.7) and not run.
- Gaps vs Android: "tabs" tool reports the current tab only; the button uses a ring plus "AI" until the Orion logo resource is wired; settings is a plain window, not AdwPreferencesDialog.

## Windows status (claude/desktop-builds)
- `Orion/Services/Ai/`: `OrionAssistant.cs` (providers, loop, model list, allowlist), `AiStore.cs` (Credential Locker + settings JSON), `AiController.cs` (floating button, chat panel, settings dialog, browser tools). Attached in `MainWindowContent` right after `InitializeComponent()`.
- `OrionAssistant.cs` (no WinUI) is compiled with warnings-as-errors and unit-checked on Linux by `platforms/windows-ai-core-test` (CI: `ai-core-test.yml`). `AiController.cs`/`AiStore.cs` (WinUI, Credential Locker) are NOT compiled; the full app needs the generated `NativeTypes.cs` and the native backend.
- Gaps: (1) the backend only has fire-and-forget `ExecuteJavaScript`: `page_text` is disabled (the tab-title workaround leaked page text into history, removed) and click/type/scroll report only that the command was sent, until an evaluate-with-result export exists; (2) no private-window flag exists in the Windows UI layer, `AiController.IsPrivateWindow` must be wired to it before release; (3) button uses a ring plus "AI", not the Orion logo; (4) `tabs` lists the active group only.
