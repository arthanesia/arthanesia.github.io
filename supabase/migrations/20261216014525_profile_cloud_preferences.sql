alter table public.profiles
  add column if not exists dark_mode boolean not null default false,
  add column if not exists ai_consent boolean not null default false;

comment on column public.profiles.dark_mode is
  'The signed-in user preferred dark interface mode. Synced across Arthanesia installs.';
comment on column public.profiles.ai_consent is
  'Explicit account-level opt-in for online AI analysis. Defaults to false; clients must still check and send consent.';
