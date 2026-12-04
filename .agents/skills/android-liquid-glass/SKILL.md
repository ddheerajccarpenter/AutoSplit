---
name: android-liquid-glass
description: Android Jetpack Compose and Material 3 translation of the installed web Liquid Glass navigation lens pattern (@zakisheriff/liquid-glass LensTrack/GlassNav/spring/refraction engines paired with Material 3 tokens). Use when building or reviewing floating pill bottom navigation bars with hold-to-lift glass lenses, continuous finger-tracked tab sliding, directional jelly stretch, optical refraction, dark theme adaptation, and reduced-motion/TalkBack accessibility on Android.
---

# Android Liquid Glass (Jetpack Compose + Material 3)

## Origin & Web Source Inspection

This companion skill translates the web Liquid Glass lens mechanics into Jetpack Compose for Android.

- **Global Antigravity skill check**: `~/.gemini/skills/liquid-glass-design/SKILL.md` (installed via `skillfish` from `affaan-m/ecc`, `docs/ja-JP/skills/liquid-glass-design`) is currently a stub translation placeholder pointing to `D:/tmp/ECC/skills/liquid-glass-design/SKILL.md`, with no local implementation files.
- **Inspected web implementation**: All concrete visual and physics translations below come directly from the project's installed `@zakisheriff/liquid-glass` package (`web/node_modules/@zakisheriff/liquid-glass/dist/index.mjs` and `index.css`, modules `src/engine/spring.ts`, `src/engine/lensTrack.ts`, `src/engine/refraction.ts`, `src/components/internal/LensTrack.tsx`, and `src/components/GlassNav/GlassNav.tsx`) alongside this repo's `apple-design` and `material-design-3-ui` skills.

---

## Web → Android Jetpack Compose Translation Map

| Web (`@zakisheriff/liquid-glass`) | Android Jetpack Compose / M3 Equivalent | Notes & Physics Values |
| --- | --- | --- |
| Dual indicator nodes: `.lg-track__select` + `.lg-track__lens` | Resting M3 pill (`primaryContainer`) + lifted translucent glass lens (`LiquidGlassLens`) | Resting pill fades smoothly out as `lift` rises (`alpha = (1f - lift * 2.2f).coerceIn(0f, 1f)`). Never replace the bar chrome itself with full-screen blur. |
| Lens overhang (`overhang = 14px`, `spread = 0.3`) | Unclipped parent `Box` around bar background (`Modifier.clip` ONLY on bar backdrop layer) | Top and bottom edges of the lifted lens protrude cleanly (`~6.dp`–`8.dp`) above/below the inner tab slot (`lift` factor `0f..1f`). |
| `SPRINGS.lift` `(0.26s, ζ=0.78)` & `SPRINGS.settle` `(0.45s, ζ=0.46)` | `Animatable<Float>` with `spring(dampingRatio = 0.78f, stiffness = 580f)` on hold lift and `spring(dampingRatio = 0.48f, stiffness = 220f)` on release settle | Lift rises crisply with minimal overshoot; release settles back into resting pill with one short, damped bounce. |
| `SPRINGS.drag` `(0.12s, ζ=0.92)` + `rubberband(overshoot, give, 0.55)` | Pointer-driven `dragX` tracking `anchorX + (pointerX - startX)` clamped with soft asymptotic rubber-banding at bar ends | Preserves initial finger-to-pill offset (`grabOffset == 0 jump`) so touching off-center never snaps the pill under the finger. |
| `SPRINGS.snap` `(0.36s, ζ=0.72)` | `Animatable<Float>` `snap` spring (`dampingRatio = 0.72f, stiffness = 310f`) | Snaps lens X cleanly to nearest tab center on release or bar cancel. |
| `SPRINGS.jelly` + `tanh(abs(v) / 1600)` | `VelocityTracker` horizontal px/s feeding `squashTarget = 0.14f * tanh(abs(vx) / 1600f)` via underdamped `spring(dampingRatio = 0.30f, stiffness = 420f)` | Lens stretches horizontally (`scaleX = 1 + squash`) and thins vertically (`scaleY = 1 - squash * 0.6f`) while sliding fast, relaxing smoothly as the finger slows or reverses. |
| Pointer hold vs tap disambiguation (`suppressClick`) | Unified `pointerInput` using `awaitPointerEventScope.withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis)` + separate `semantics { onClick }` for TalkBack | Tap on unselected tab navigates immediately on release; long-press on selected tab activates `LongPress` haptic + lens lift & slide. Completed drags consume events and never double-fire tap. |
| SVG displacement / lens refraction (`zoom 1.04`, specular rim light, contact shadow) | Android 13+ AGSL `RuntimeShader` + `RenderEffect.createRuntimeShaderEffect` behind foreground labels/icons + fallback translucent tint, bright rim `BorderStroke`, and elevation shadow on API 26–32 | Concentrates distortion strictly on the moving lens surface while keeping Material 3 tab icons and labels sharp. Light theme uses defined cool/neutral rim highlight + soft shadow for near-white `#FAF8F4` visibility. |
| `[data-previewing]` / `[data-lg-preview]` | Nearest tab calculation (`round(clampedX / slotWidthPx)`) drives local `previewDestination` emphasis (subtle `1.07f` scale + high-contrast active color) | Drag preview state stays strictly local to the bar; `NavController` route commits **once** only on valid in-bar release onto a different destination. |

---

## Behavior Checklist

1. **Navigation Controller Source of Truth**: Read selected tab from `NavController.currentBackStackEntryAsState()`, keep `isLifted` / `dragOffsetPx` local to the bottom bar, and preserve Android Back stack and per-tab `saveState`/`restoreState`.
2. **Release vs Cancel**:
   - Release inside bar bounds (vertical tolerance `±44.dp`, horizontal tolerance `±32.dp`): snap to nearest tab with damped settle bounce; navigate only if target tab changed.
   - Release outside bar bounds or system cancel (`PointerEvent` canceled): animate lens back to current selected tab without navigating.
3. **Accessibility & Reduced Motion**:
   - Keep `Role.Tab`, `selected`, `contentDescription`, and `semantics { onClick }` intact for TalkBack & keyboard/switch users.
   - Observe `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`: skip jelly stretch, lift overhang overshoot, and spring bounce while keeping instant state feedback and navigation functional.
   - Keep `navigationBarsPadding()` + `48.dp`+ touch targets intact and never obscure the floating `+` button.
