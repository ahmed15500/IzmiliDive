create table if not exists public.izmili_commands (
  id uuid primary key default gen_random_uuid(),
  type text not null,
  args jsonb not null default '{}'::jsonb,
  confirm boolean not null default false,
  status text not null default 'pending',
  result jsonb,
  created_at timestamptz not null default now(),
  done_at timestamptz
);
alter table public.izmili_commands enable row level security;
-- No policies: only the service-role key (inside the Edge Function) can touch this table.
create index if not exists izmili_commands_status_created on public.izmili_commands(status, created_at);
