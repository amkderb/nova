-- Nova + Novex shared tables (one memory/profile and one conversation history for both apps).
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
alter table public.nova_profile enable row level security;
alter table public.nova_sessions enable row level security;
alter table public.nova_messages enable row level security;
alter table public.nova_notes enable row level security;
alter table public.nova_proactive enable row level security;
-- No anon policies: only the Edge Functions (service role) read and write these tables.
