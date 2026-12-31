# Nova + Novex

Two Android apps, one repo. Built for Ace, by Pally.

- **Nova** (`com.ace.nova`) — the lean one: chat, voice, coding mode, device actions, wake word, themes, import flow, proactive notifications, accounts. Its only brain is **nova-v0**, our own tiny model trained from scratch. No external AI.
- **Novex** (`com.ace.novex`) — Nova's older brother: everything Nova has, plus free OpenRouter heavy-model fallback (when our model is too weak), vision (images), document reading, image generation (free Pollinations URL), longer memory, multi-step agent tools. Calmer, more mature voice/persona.

Both apps share **one account, one memory/profile and one conversation history** (same Supabase tables, same account id), so what you tell Nova, Novex knows.

## Honest limits (read this)

- **nova-v0 is weak.** It is a 636k-parameter, 3-layer transformer with its own 1024-merge byte-level BPE tokenizer, trained ~1500 steps on a ~17 KB synthetic dialogue corpus on a free CPU. It handles greetings, identity questions, simple code basics and a few command phrases; everything else is a miss. A from-scratch model of this size and budget stays weak for a long time. The full pipeline is here to scale later (bigger corpus, more steps, bigger config exported to the same Edge runtime; a few-hundred-MB checkpoint is allowed by the pipeline but the Edge Function CPU limit keeps v0 small).
- **No Android VM in an APK.** "Android control" is an AccessibilityService screen-control panel (read screen / tap text / tap xy / type / back / home) on the user's own phone, gated by the permission checklist and a confirm dialog; it is not a virtual machine.
- **Linux Mint is functional but cloud and ephemeral.** `.github/workflows/mint-shell.yml` runs your command inside a real Linux Mint container (`linuxmintd/mint22.2-amd64`) on GitHub Actions: `apt-get`, `pip`, `npm`, writing files and running programs all really happen there, results come back to the app. It needs a GitHub token with `repo` + `workflow` scope and a network; each run is a fresh container (files do not persist between runs unless you write them somewhere). No root phone sandbox; no on-device Linux.
- **Browser** is an in-app WebView the app can read (page text → clipboard/chat) and drive (tap element by text) — subject to websites' own protections.
- **Novex heavy models need a free OpenRouter key** in the Supabase secret `NOVEX_OPENROUTER_KEY` (or `OPENROUTER_API_KEY`). Without it Novex falls back to nova-v0 only.
- **Proactive WhatsApp** needs a free relay: `CALLMEBOT_APIKEY` (CallMeBot personal key) or `NOVA_WHATSAPP_WEBHOOK` + `NOVA_WHATSAPP_KEY` (any relay that accepts POST {to,text}). In-app proactive notifications always work (WorkManager polls the function hourly, respecting your quiet hours; max 3/day server-side).
- **Email code login** needs a mail relay secret `RESEND_API_KEY`; username + password works now.
- **Connectors:** GitHub works with a personal token (repos/notifications read, Mint shell); WhatsApp/Gmail are via NotificationListener (permission-based notification reading) + quick links. Full OAuth connectors need your own OAuth app credentials.
- **Voice** uses Android's SpeechRecognizer / TextToSpeech; on a de-Googled ROM without a recognition service the app says so plainly instead of pretending.
- **Server CPU:** the Edge Function runs the transformer in TypeScript (KV cache, ~640k params). It answered in well under a second in tests.

## Features

- Chat UI: text + voice (mic), TTS auto-speak, voice picker with preview, pitch/speed, different defaults per app (Nova 0.92/1.0 deep; Novex 0.82/0.94 mature).
- Wake word (foreground service, looped SpeechRecognizer): Nova says "nova"; Novex says "novex" or "nova". Tap-to-talk fallback.
- Coding mode: syntax-highlighted code blocks with copy button; coding system prompt on Novex.
- Web search toggle: backend does live free search (DuckDuckGo HTML + DDG API + Wikipedia en/ar), feeds results into the prompt and returns sources shown under the reply.
- Device actions: alarms, timers, reminders, notes, open apps (local command parser + model `[[action:...]]` tags). Permission checklist + ask-before-acting dialog (allow once / always allow / cancel).
- Themes: custom theme engine. Presets: `nova`, `jinwoo`, `suho`, `cha hae in`, `baek`, `mace`, `minecart tnt`, `axe and shield`, `sword`. Defaults: **Nova = suho, Novex = jinwoo**. Editor with hex + R/G/B sliders, contrast warning, my themes, export/import code (`NOVATHEME1|name|Dark|...|1`, cut/invalid codes rejected).
- Import from another AI: copy the universal prompt, paste the other AI's reply back, parse into facts + persona, preview, save to memory (shared across apps/devices).
- Memory: facts list, persona, instructions; retrieval from past chats (keyword memory search + snippets injected into prompts); "export chats as training data" (`<|endoftext|>` pairs).
- Accounts: register/login with username or email + password (PBKDF2-SHA256 in the Edge Function), optional email code login (needs RESEND_API_KEY), multiple accounts per device each with its own memory, same account restores memory on another phone. Account id `ace` is the default local account.
- Onboarding: quiet hours chosen by the user on first open (no fixed hours), default theme per app.
- Proactive: hourly WorkManager check → backend decides (due reminders/notes, morning line, check-in; quiet hours respected, max 3/day) → in-app notification + optional WhatsApp relay.
- Hidden folder: app-private `files/.nova/state.json` keeps settings/memory caches; settings has backup/restore via clipboard too.
- Icons: Nova = cyan-white four-point star on deep navy; Novex = sharper gold-edged star inside a thin gold ring on near-black (original vector art).

## Model + backend

- `model/`: `tokenizer.py` (byte-level BPE), `build_corpus.py`, `train.py` (PyTorch CPU transformer, RMSNorm, causal attention, GELU, tied embeddings; exports `tokenizer.json`, `weights.bin` with `NOVA0001` header, `config.json`, `model_card.json`).
- `.github/workflows/train.yml`: trains on free GitHub Actions CPU and publishes the files to the `model-latest` release.
- `supabase/nova-schema.sql`: tables `nova_profile`, `nova_sessions`, `nova_messages`, `nova_notes`, `nova_proactive`, `nova_accounts`, `nova_login_codes` (shared by both apps).
- Supabase Edge Functions: `nova-chat` (own model only) and `novex-chat` (own model + OpenRouter free fallback + vision/docs/image/agent loop). Both implement the TS transformer runtime (BPE + attention with KV cache), web search, proactive, notes, accounts, import parsing, training export.
- `model-latest` release hosts the model files the functions fetch. `edge-assets`/`edge-v2..v4` releases hold the deployed function sources (the repo copy is `supabase/functions/nova-chat/index.ts`; `novex-chat` is the same file with `EDITION = "novex"`).

## Build

Push to main (or run `Build APKs`). Release `latest` gets `nova-<sha>.apk`, `nova-arm64-<sha>.apk`, `nova-arm32-<sha>.apk`, `nova.apk` and the same four for `novex`.
