# AuraType AI

100% offline Android writing assistant & floating Spatial Glass orb powered by on-device **Gemini Nano** (ML Kit GenAI Prompt API via AICore) and switchable **Gemma 4 / LiteRT-LM** (`.litertlm`).

## Features
- **Floating Interactive Orb (`GlowAccessibilityService`)**: Appears automatically beside your keyboard in external apps (auto-hidden inside AuraType, nudged above the keyboard, drag to bottom pill to snooze, long-press to mute per app).
- **Vision Eclipse & Orb Designer (`GlowOrbView` / `OrbStudioView`)**: GPU AGSL `RuntimeShader` obsidian glass orb + zero-alloc cached Aurora Crystal mode + visibility-aware animation pausing and live customization.
- **Translucent Spotlight Rewrite Tray (`RewriteActivity`)**: Runs in a foreground single-instance task over apps with scrollable editable output, instant Stop, Custom instruction mode, 1-tap offline **Smart Replies** from visible chat context, and reliable `ACTION_SET_TEXT` + `ACTION_PASTE` replacement.
- **Obsidian Spatial Glass Chat Studio (`MainActivity`)**: Offline multi-turn chat with persistent Gemma 4 KV-cache, optional Deep Thinking mode, automatic idle RAM unload, crisp multi-page PDF & EXIF-aware Camera/Image vision, Android Share target (`ACTION_SEND`), formatted Markdown, local chat persistence, and zero `INTERNET` permission.

## Build & Deploy
```powershell
# Build APK only
.\build-apk.ps1

# Build, install onto connected Android device via ADB, and launch
.\build-apk.ps1 -Install -Launch
```
