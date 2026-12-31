# Setup

Already done by Pally:
1. SQL run in Supabase project `wwomsattpwhyddvweutj` (`supabase/nova-schema.sql`).
2. Edge Functions `nova-chat` and `novex-chat` deployed and tested (`ping` ok, `chat` answered with nova-v0).
3. nova-v0 model trained and published to release `model-latest`.

Optional secrets (Supabase Dashboard -> Edge Functions -> Secrets):
- `NOVEX_OPENROUTER_KEY` — free OpenRouter API key for Novex heavy fallback (also enables vision, docs, coding quality, agent loop).
- `CALLMEBOT_APIKEY` (and optional `NOVA_WHATSAPP_TO`, default +201158161000) or `NOVA_WHATSAPP_WEBHOOK` + `NOVA_WHATSAPP_KEY` — proactive messages to WhatsApp.
- `RESEND_API_KEY` (+ optional `NOVA_MAIL_FROM`) — email code login.

In the apps:
- Connectors -> paste a GitHub classic token with `repo` + `workflow` scope to use the Linux Mint cloud shell and GitHub reads.
- Permissions -> tick what each assistant may do; it still asks before each action unless you tap "always allow".
- Settings -> Accounts -> register or login; the same account on any phone restores memory and chats.

Retrain the model: Actions -> "Train Nova model" (workflow_dispatch), or push changes under `model/`. It retrains on free CPU and replaces the `model-latest` release assets.
