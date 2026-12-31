-- Nova + Novex schema (v5). Two separate sets of tables: nova_* for Nova, novex_* for Novex.
-- Shared control tables: model_config (per edition), plus per-edition debug_log / distill / action_log.
-- Only the Edge Functions (service role) read and write these tables.

-- ---------- Nova tables (already in production, kept for reference) ----------
create table if not exists public.nova_profile (
  account_id text primary key,
  facts jsonb not null default '[]'::jsonb,
  persona text not null default '',
  instructions text not null default '',
  updated_at timestamptz not null default now()
);
create table if not exists public.nova_sessions (
  id text primary key,
  account_id text not null,
  title text not null default 'New chat',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists public.nova_messages (
  id bigserial primary key,
  session_id text not null references public.nova_sessions(id) on delete cascade,
  account_id text not null,
  role text not null,
  content text not null,
  model text,
  sources jsonb,
  actions jsonb,
  created_at timestamptz not null default now()
);
create index if not exists nova_messages_session_idx on public.nova_messages(session_id);
create index if not exists nova_sessions_account_idx on public.nova_sessions(account_id);
create table if not exists public.nova_notes (
  id bigserial primary key,
  account_id text not null,
  text text not null,
  kind text not null default 'note',
  due_at timestamptz,
  done boolean not null default false,
  created_at timestamptz not null default now()
);
create table if not exists public.nova_proactive (
  id bigserial primary key,
  account_id text not null,
  kind text not null,
  text text not null,
  created_at timestamptz not null default now()
);
create table if not exists public.nova_accounts (
  id text primary key,
  username text not null,
  email text,
  pass_hash text not null default '',
  salt text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists public.nova_login_codes (
  id bigserial primary key,
  email text not null,
  code text not null,
  expires_at timestamptz not null,
  used boolean not null default false,
  created_at timestamptz not null default now()
);

-- ---------- Novex tables (same shape as nova_*, fully separate accounts / memory / chats) ----------
create table if not exists public.novex_accounts (
  id text primary key,
  username text not null,
  email text,
  pass_hash text not null default '',
  salt text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists public.novex_login_codes (
  id bigserial primary key,
  email text not null,
  code text not null,
  expires_at timestamptz not null,
  used boolean not null default false,
  created_at timestamptz not null default now()
);
create table if not exists public.novex_profile (
  account_id text primary key,
  facts jsonb not null default '[]'::jsonb,
  persona text not null default '',
  instructions text not null default '',
  updated_at timestamptz not null default now()
);
create table if not exists public.novex_sessions (
  id text primary key,
  account_id text not null,
  title text not null default 'New chat',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists novex_sessions_account_idx on public.novex_sessions(account_id);
create table if not exists public.novex_messages (
  id bigserial primary key,
  session_id text not null references public.novex_sessions(id) on delete cascade,
  account_id text not null,
  role text not null,
  content text not null,
  model text,
  sources jsonb,
  actions jsonb,
  created_at timestamptz not null default now()
);
create index if not exists novex_messages_session_idx on public.novex_messages(session_id);
create table if not exists public.novex_notes (
  id bigserial primary key,
  account_id text not null,
  text text not null,
  kind text not null default 'note',
  due_at timestamptz,
  done boolean not null default false,
  created_at timestamptz not null default now()
);
create table if not exists public.novex_proactive (
  id bigserial primary key,
  account_id text not null,
  kind text not null,
  text text not null,
  created_at timestamptz not null default now()
);

-- ---------- Shared model config (one row per edition: nova | novex) ----------
create table if not exists public.model_config (
  edition text primary key,
  models jsonb,
  mode text,
  model_base text,
  temperature double precision,
  updated_at timestamptz not null default now()
);

-- ---------- Per-edition diagnostics, distillation and action log ----------
create table if not exists public.nova_debug_log (
  id bigserial primary key,
  account_id text not null default '',
  action text not null default '',
  model text not null default '',
  ok boolean not null default true,
  ms bigint not null default 0,
  note text not null default '',
  detail text,
  created_at timestamptz not null default now()
);
create index if not exists nova_debug_log_account_idx on public.nova_debug_log(account_id);
create table if not exists public.novex_debug_log (
  id bigserial primary key,
  account_id text not null default '',
  action text not null default '',
  model text not null default '',
  ok boolean not null default true,
  ms bigint not null default 0,
  note text not null default '',
  detail text,
  created_at timestamptz not null default now()
);
create index if not exists novex_debug_log_account_idx on public.novex_debug_log(account_id);
create table if not exists public.nova_distill (
  id bigserial primary key,
  account_id text not null default '',
  prompt text not null,
  reply text not null,
  model text not null default '',
  source text not null default 'fallback-model',
  created_at timestamptz not null default now()
);
create index if not exists nova_distill_account_idx on public.nova_distill(account_id);
create table if not exists public.novex_distill (
  id bigserial primary key,
  account_id text not null default '',
  prompt text not null,
  reply text not null,
  model text not null default '',
  source text not null default 'fallback-model',
  created_at timestamptz not null default now()
);
create index if not exists novex_distill_account_idx on public.novex_distill(account_id);
create table if not exists public.nova_action_log (
  id bigserial primary key,
  account_id text not null default '',
  action text not null default '',
  detail text not null default '',
  ok boolean not null default true,
  model text not null default '',
  created_at timestamptz not null default now()
);
create index if not exists nova_action_log_account_idx on public.nova_action_log(account_id);
create table if not exists public.novex_action_log (
  id bigserial primary key,
  account_id text not null default '',
  action text not null default '',
  detail text not null default '',
  ok boolean not null default true,
  model text not null default '',
  created_at timestamptz not null default now()
);
create index if not exists novex_action_log_account_idx on public.novex_action_log(account_id);

-- ---------- Row level security: on, no anon policies (Edge Functions use the service role) ----------
alter table public.nova_profile enable row level security;
alter table public.nova_sessions enable row level security;
alter table public.nova_messages enable row level security;
alter table public.nova_notes enable row level security;
alter table public.nova_proactive enable row level security;
alter table public.nova_accounts enable row level security;
alter table public.nova_login_codes enable row level security;
alter table public.novex_accounts enable row level security;
alter table public.novex_login_codes enable row level security;
alter table public.novex_profile enable row level security;
alter table public.novex_sessions enable row level security;
alter table public.novex_messages enable row level security;
alter table public.novex_notes enable row level security;
alter table public.novex_proactive enable row level security;
alter table public.model_config enable row level security;
alter table public.nova_debug_log enable row level security;
alter table public.novex_debug_log enable row level security;
alter table public.nova_distill enable row level security;
alter table public.novex_distill enable row level security;
alter table public.nova_action_log enable row level security;
alter table public.novex_action_log enable row level security;

-- ---------- Shared learning (v6): teacher pairs + harvested vocabulary, shared by ALL accounts and BOTH apps ----------
-- Novex's heavy-model answers are teacher pairs for Nova's training (teacher-student loop); Nova and Novex share one vocabulary.
create table if not exists public.shared_distill (
  id bigserial primary key,
  edition text not null default '',
  account_id text not null default '',
  prompt text not null,
  reply text not null,
  own_reply text not null default '',
  model text not null default '',
  source text not null default 'heavy',
  created_at timestamptz not null default now()
);
create index if not exists shared_distill_created_idx on public.shared_distill(created_at);
create table if not exists public.shared_vocab (
  word text primary key,
  hits integer not null default 1,
  learned_from text not null default '',
  updated_at timestamptz not null default now()
);
alter table public.shared_distill enable row level security;
alter table public.shared_vocab enable row level security;
