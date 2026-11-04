-- Short, human-friendly, unique match ID (e.g. SK-7K2M9Q) that viewers can search for or share.
-- Alphabet skips look-alike characters (0/O, 1/I/L).

alter table public.matches add column if not exists match_code text;

create or replace function public.gen_match_code() returns text language plpgsql as $$
declare
  chars text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  code text; i int;
begin
  loop
    code := 'SK-';
    for i in 1..6 loop
      code := code || substr(chars, 1 + floor(random() * length(chars))::int, 1);
    end loop;
    exit when not exists (select 1 from public.matches where match_code = code);
  end loop;
  return code;
end $$;

create or replace function public.set_match_code() returns trigger language plpgsql as $$
begin
  if new.match_code is null then new.match_code := public.gen_match_code(); end if;
  return new;
end $$;

drop trigger if exists matches_set_code on public.matches;
create trigger matches_set_code before insert on public.matches
  for each row execute function public.set_match_code();

update public.matches set match_code = public.gen_match_code() where match_code is null;
alter table public.matches alter column match_code set not null;
create unique index if not exists matches_match_code_key on public.matches (match_code);
