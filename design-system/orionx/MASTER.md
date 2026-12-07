# OrionX desktop visual contract

User reference: supplied 1536×864 OrionX mountain-lake/nebula mockup, 2026-12-07. This supersedes prior generic browser mockups.

## Reference geometry (logical pixels at 1536×864; approximate measurements)
- Outer frame: 10px inset, 28px radius; tab/title region 60px high.
- Left rail: x=10–129, y=60–858; 120px width; 84px navigation slots; selected Home outlined in violet.
- AI panel: x=1242–1526, y=79–741; 284px width, 22px radius, 20px padding; independently collapsible.
- Home: logo centred in available content, heading 56px, subtitle 22px; search pill ~892×80px, radius 40px.
- Shortcut tiles: ~100×96px, radius 18px, 22px gaps; icons 38px, labels 14px.
- Feature strip: ~822×112px, radius 26px; six equal columns.
- Use actual supplied OrionX brand asset, separate clean landscape art, native controls, not a flattened screenshot.

## Shared semantic tokens (approximate visual samples, not measured exact colours)
canvas #080D1B; rail #101827; surface #151C31; elevated #22273D; text #F2F5FF; muted #B7C2D7; cyan #55C8FF; violet #A45EFF; success #55DC91; outline #414E70.
Gradient accent: cyan -> periwinkle -> violet; glow reserved for selected navigation, search focus and AI. Avoid glow on ordinary text. Native system font (Segoe UI Windows, system sans Linux); weights 400/500/600; minimum 14px labels, 44px interactive targets.

## Native implementation
Windows WinUI: shared theme dictionaries, reusable rail item, shortcut tile, feature tile, AI action button; preserve existing tab models, navigation, profile and webview hosts. Linux GTK4: equivalent CSS classes and widgets, no web shell rewrite. All interactive elements must bind real commands; unknown capability disabled with reason. Home search submits actual URL/search or explicit AI query; AI panel is optional prompt launcher, responses use content viewport. Voice requires microphone consent. No API keys or account data in rendered assets. Passwords link to existing protected manager, never expose stored credentials in home UI. Weather reflects real configured data and timestamps; sync states reflect actual authorisation. No private history on home.

## Responsive behavior
At >=1400px show full reference composition; below 1200px collapse AI panel by default; below 1000px rail becomes icon-only with accessible names; shortcuts/features wrap or scroll within content; never obscure normal navigation. Respect system DPI, keyboard focus, reduced motion, high contrast, private mode. Keep native window controls.

## Acceptance
Capture actual home, active web tab, AI open/closed, settings and private mode on Windows and Linux at 1536x864, 1280x720, 1024x768, 100–200% scaling where available. Compare to reference: silhouette, spacing, typography, colour and component positions; no claim of pixel-perfect without comparison. Test keyboard navigation, all commands, real AI and sync errors, narrow layout, browser launch/navigation. Build separate prerelease artifacts; no stable promotion before review.
