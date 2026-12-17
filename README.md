# AuraType AI

100% offline Android writing assistant & floating Spatial Glass orb powered by on-device **Gemini Nano** (ML Kit GenAI Prompt API via AICore).

## Features
- **Floating Interactive Orb (`GlowAccessibilityService`)**: Appears automatically beside your keyboard in messaging apps (WhatsApp, Messages, Telegram), freely movable anywhere on screen.
- **Vision Eclipse & Orb Designer (`GlowOrbView` / `OrbStudioView`)**: GPU AGSL `RuntimeShader` Apple visionOS-style obsidian glass orb + preserved Aurora Crystal mode + live oscillation speed, amplitude, brightness, size, shell, and color customization.
- **Translucent Spotlight Rewrite Tray (`RewriteActivity`)**: Runs in a foreground single-instance task over apps (preventing AICore background error 30) to fix grammar, translate Hinglish <-> English, adjust tone (Casual, Polite, Short), and apply cleanly back to the active text field.
- **Obsidian Spatial Glass Chat Studio (`MainActivity`)**: Offline multi-turn Gemini Nano chat and writing tools with zero `INTERNET` permission.

## Build
```powershell
.\build-apk.ps1
```
