create or replace function public.arthanesia_keepalive()
returns jsonb
language sql
volatile
security invoker
set search_path = ''
as $function$
  select pg_catalog.jsonb_build_object(
    'ok', true,
    'server_time', pg_catalog.clock_timestamp()
  );
$function$;

revoke all on function public.arthanesia_keepalive() from public;
grant execute on function public.arthanesia_keepalive() to anon, authenticated;

comment on function public.arthanesia_keepalive()
is 'Minimal read-only database heartbeat for an external uptime scheduler. Does not read or mutate customer data.';
