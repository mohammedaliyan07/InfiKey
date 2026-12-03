# FEATURES.md — the full InfiKey feature registry

InfiKey ships **82 features across 6 categories**. Every feature below is real code in this
repository (the registry lives in
[`app/src/main/java/com/infikey/prefs/Features.kt`](../app/src/main/java/com/infikey/prefs/Features.kt)),
and every toggleable one can be switched on/off from **InfiKey Settings → Features**.
Features marked *off* by default are opt-in so the first-run keyboard stays clean.

> **Changelog — this build (feature cleanup):** five features were removed per
> product decision: adjustable key height, spacebar trackpad mode, swipe
> spacebar → switch language, per-app language memory and elder mode. The
> registry now holds 82 features; the removed ids and their settings UI are
> gone (per-app AI tone memory is kept). The keyboard uses a fixed 52 dp key
> height, and language switching stays on the globe key only.
>
> **Changelog — this build:** the ~750 MB bundled-APK CI variant and the APK model
> extraction were removed (models download on device); the keyboard-not-opening bug
> was fixed by making the IME lifecycle crash-proof (each panel builds in its own
> try/catch, the input view can no longer be killed by one broken section); cloud
> API keys finally got a real editor (Settings → AI → + Add cloud endpoint / Edit —
> name, base URL, key, model); **new features #86–#87**: delete downloaded models
> (per-model Delete with confirmation, loaded model is unloaded first, disk space
> freed) and stop/cancel an in-progress model download (partial `.part` files are
> cleaned up). Uncaught crashes are now logged to `files/crash_log.txt` so they can
> be reported without adb.
>
> **Changelog — build fix (c1a5071):** part 2a introduced a Kotlin type
> error in the new safe-grapheme backspace — `InputConnection.getTextBeforeCursor`
> returns a `CharSequence` and was passed straight into `SmartText.clusterLen`,
> which takes a `String`. CI failed on every commit from 2be3b47 through 82ac00a
> (runs #14–#21) because of it. Fixed by materializing the text
> (`?.toString() ?: ""`) before use; verified locally: `:app:compileDebugKotlin`
> and a full `assembleDebug` (native llama.cpp included, arm64-v8a + x86_64)
> both succeed, producing a working 28 MB debug APK. No feature behavior
> changed — this release only restores a green build for all 85 features.
>
> **Changelog — toggle wiring (82ac00a):** all 85 registry toggles in
> Settings → Features now control real behavior. `Prefs.feature()` is a central
> resolver (toggle ↔ dedicated screen stay in sync) and `Prefs.setFeature()`
> writes the canonical accessor. Newly wired/implemented in that build:
> long-press popups, cursor drag on spacebar, spacebar trackpad fine mode,
> swipe-up-on-space → language switch, selection mode (hold shift + slide),
> caps-lock double-tap, swipe-to-delete wipe, number pad on numeric fields,
> safe grapheme delete (ZWJ emoji + Indic matra/virama chains delete whole),
> Dev/Markdown/script toggles gate the layout switcher, system-clipboard
> listener feeds clipboard history (recording honors its toggle), pin / clean /
> translate / edit / ask-AI clipboard actions gated, AI panel chips gated
> (rewrite, fix, continue, reply ×3, TL;DR, translate, festival), AI typing +
> read-aloud + per-app tone + Style DNA honored, offline mode forces on-device,
> cloud-off hides endpoints, router-off forces the fast engine, any-GGUF import
> gating, neumorphic rendering, photo keyboard + blur/dim sliders (sliders are
> new), Google Fonts catalog / font list / .ttf import / theme codes / theme
> editor / built-in themes sections gated, auto-emoji on sentence end,
> Indian greetings chips, date chips, macros, text→emoji, lakh/Indic numerals,
> Indic font pack (system Noto for Indic layouts), accessibility contrast.
>
> **Changelog — previous build (37d789b):** every feature below was implemented
> as real behavior. In that build: number row,
> auto-capitalisation, undo chip + history stack, numbered-list continuation,
> glide trail, spacebar trackpad slide, incognito enforcement on password/phone
> fields + safe-app list, smart chips (inline calculator, lakh/crore grouping,
> Indic numerals, case cycle, emoji-from-text, date chips, Field Genius
> autofill, auto script-switch hint), AI tone check, read-back before send,
> per-app AI tone memory, AI transparency log, Keystore-encrypted cloud keys,
> press-animation styles, sound packs, real background blur, idle glow, theme
> editor, 24-font Google Fonts catalog download, clipboard clean/→script/
> ask-AI/edit, emoji kaomoji + recents tabs, 15 Unicode text styles, biometric
> lock, data audit screen, backup/restore, my-facts editor.

## Typing (21)

| # | Feature | What it does | Default |
| --- | --- | --- | --- |
| 1 | Glide typing | Slide finger across letters to type words | on |
| 2 | Next-word suggestions | 3 predictions above the keyboard | on |
| 3 | Auto-correct | Fix mistyped words automatically | on |
| 4 | Auto-capitalisation | Capitalize sentences and proper nouns | on |
| 5 | Number row | Show digits above letters | off |
| 6 | Long-press popups | Accents, digits and symbols on long-press | on |
| 7 | Haptic feedback | Vibrate on key press | on |
| 8 | Key sounds | Play a sound on key press | off |
| 9 | One-handed mode | Shift keyboard left or right | off |
| 10 | Undo / redo | Shake-free undo of recent edits | on |
| 11 | Cursor drag on spacebar | Move the caret by sliding on space | on |
| 12 | Selection mode | Select text with arrow keys | off |
| 13 | Dedicated number pad | Full keypad for number fields | on |
| 14 | Dev layout | Programming symbols under your thumbs | off |
| 15 | Markdown layout | `**` `##` `` ` `` `[]` shortcuts row | off |
| 16 | Delete word | Backspace removes whole words on swipe | on |
| 17 | Safe grapheme delete | Never splits emoji or Indic clusters | on |
| 18 | Double-space period | Tap space twice for a full stop | on |
| 19 | Voice typing | System speech-to-text | on |
| 20 | Double-tap caps lock | Lock caps with two shift taps | on |
| 21 | Swipe-to-delete | Slide left on backspace to wipe fast | on |

## Languages & Scripts (15)

| # | Feature | What it does | Default |
| --- | --- | --- | --- |
| 22 | Latin (English + more) | QWERTY with accents | on |
| 23 | Devanagari | Hindi, Marathi, Nepali, Sanskrit | on |
| 24 | Bengali | Bangla, Assamese, Manipuri | on |
| 25 | Tamil | Full vowel/consonant grid | on |
| 26 | Telugu | Full vowel/consonant grid | on |
| 27 | Kannada | Full vowel/consonant grid | on |
| 28 | Malayalam | Full vowel/consonant grid | on |
| 29 | Gujarati | Full vowel/consonant grid | on |
| 30 | Gurmukhi | Punjabi | on |
| 31 | Odia | Odia script grid | on |
| 32 | Urdu (RTL) | Right-to-left Perso-Arabic | on |
| 33 | Ol Chiki | Santali script | on |
| 34 | Live transliteration | Type `namaste` → नमस्ते in 8 languages | off |
| 35 | Indic number formatting | 1,00,000-style grouping (en-IN) | on |
| 36 | Indic font pack | Noto fonts for every supported script | on |

**Dictionaries:** 11 bundled word-frequency dictionaries power suggestions, completion,
autocorrect and glide scoring — English, Hindi, Bengali, Tamil, Telugu, Kannada, Malayalam,
Gujarati, Punjabi, Odia and Urdu. See
[`assets/dicts/SOURCES.md`](../app/src/main/assets/dicts/SOURCES.md) for sources and licenses.
The keyboard *learns* your words on top of these (kept on-device, see [PRIVACY.md](PRIVACY.md)).

## AI (22)

| # | Feature | What it does | Default |
| --- | --- | --- | --- |
| 37 | AI typing into any field | AI writes directly where paste is blocked | on |
| 38 | AI chat panel | Ask, instruct, iterate without leaving the field | on |
| 39 | Style rewrite bar | 14 tones for the text you're about to send | on |
| 40 | Fix grammar & spelling | One tap polish | on |
| 41 | Continue writing | AI takes over from your draft | on |
| 42 | Smart reply chips | 3 instant replies to any incoming message | on |
| 43 | Chat TL;DR | Summarize long chats in 3 lines | on |
| 44 | Form auto-fill | AI fills fields from your facts | off |
| 45 | Field Genius chips | Context chips per field type (email, URL, OTP…) | on |
| 46 | Festival & greeting generator | Diwali, Eid, Pongal, Christmas… personalised | on |
| 47 | Style DNA | 3 sliders that lock your voice into every output | on |
| 48 | Read aloud before send | Hear the draft before you commit it | off |
| 49 | Multi-model routing | Fast model for fixes, deep model for essays | on |
| 50 | Any-GGUF import | Import any GGUF: storage, folder, or URL | on |
| 51 | Any-site cloud API | Any OpenAI-compatible URL — any provider | on |
| 52 | Per-app AI tone | Formal at work, casual in chats | off |
| 53 | AI transparency log | See exactly what was sent to AI, when | on |
| 54 | Safe-app list | AI never reads fields in chosen apps | on |
| 55 | Fully offline mode | Airplane-proof on-device generation | off |
| 56 | AI translate | Quick translate chip in the panel | off |
| 57 | Delete downloaded models | Remove any GGUF from storage, free the space | on |
| 58 | Stop model downloads | Cancel an in-progress download mid-way | on |

## Look & Feel (11)

| # | Feature | What it does | Default |
| --- | --- | --- | --- |
| 59 | Built-in themes | Obsidian Aurora, Paper White, Mint Ink, Sakura Glow, Deep Ocean, Desert Gold, Carbon Mono, Indigo Night, Bamboo Green, Rose Cream | on |
| 60 | Photo keyboard | Any image as keyboard background | on |
| 61 | Blur & dim sliders | Tune photo backdrop live | on |
| 62 | Theme share codes | Export/import themes as a short code | on |
| 63 | Custom theme editor | Your colors, radius and glow | on |
| 64 | Font system | Bundled families + your own | on |
| 65 | Google Fonts catalog | Download OFL fonts in-app | on |
| 66 | Import any .ttf/.otf | Fonts from any website, stored locally | on |
| 67 | Unicode text styles | 𝐁𝐨𝐥𝐝, 𝓢𝓬𝓻𝓲𝓹𝓽, ᴍᴏɴᴏ… works in any app | on |
| 68 | Neumorphic key rendering | Skeuomorphic depth + press glow | on |
| 69 | Idle aurora | A soft light band sweeps the keys while you pause | on |

## Clipboard & History (6)

| # | Feature | What it does | Default |
| --- | --- | --- | --- |
| 70 | Clipboard history | Last 20 snippets, searchable | on |
| 71 | Pin clipboard items | Keep the essentials on top | on |
| 72 | Clipboard → clean text | Strip weird formatting & zero-width chars | on |
| 73 | Translate clipboard | One-tap translate of copied text | off |
| 74 | Edit before paste | Tweak snippets inline | on |
| 75 | Ask AI about clipboard | Summarize/extract from copied text | on |

## Smart & Fun (7)

| # | Feature | What it does | Default |
| --- | --- | --- | --- |
| 76 | Auto-emoji | Adds a fitting emoji after sentences | off |
| 77 | Text → emoji | Convert words into emoji strings | on |
| 78 | Text macros | `;email` → your address instantly | on |
| 79 | Shape gestures | Circle = undo, V = paste, Z = redo | on |
| 80 | Indian greetings pack | Namaste, Adaab, Vanakkam quick chips | off |
| 81 | Date & time chips | Insert today/tomorrow/timing formats | off |
| 82 | Accessibility | High contrast, large text, TalkBack labels | on |
