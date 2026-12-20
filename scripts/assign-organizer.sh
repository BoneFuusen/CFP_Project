#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
case "${1:-}" in
  101|102) ;;
  *) echo "Использование: ./scripts/assign-organizer.sh 101 email" >&2; exit 2 ;;
esac
test -n "${2:-}" || exit 2
docker compose exec -T mocksdb psql -X -q -U postgres -d cfp -v ON_ERROR_STOP=1 -v edition="00000000-0000-0000-0000-000000000$1" -v mail="$2" <<'SQL'
begin;
update catalog c set organizer=a.id from account a
 where c.id=:'edition'::uuid and a.email=lower(trim(:'mail')) and (organizer is null or organizer=a.id);
select exists(select from catalog c join account a on a.id=c.organizer
 where c.id=:'edition'::uuid and a.email=lower(trim(:'mail'))) as ok \gset
\if :ok
 insert into permission(subject,edition,authority)
 select organizer,id,'chair' from catalog where id=:'edition'::uuid on conflict do nothing;
 insert into audit(actor,action) select organizer::text,'bootstrap-chair/'||id from catalog where id=:'edition'::uuid;
 commit;
\else
 rollback;
 do $$ begin raise exception 'Пользователь не найден или у конференции уже есть организатор'; end $$;
\endif
SQL
