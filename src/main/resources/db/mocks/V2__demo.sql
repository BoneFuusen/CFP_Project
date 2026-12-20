create table identity_key(data text);
create table catalog(id uuid primary key, name text, zone text, deadline timestamptz);
insert into catalog values ('00000000-0000-0000-0000-000000000101','Сибирь • Backend','Asia/Omsk',now()+interval '30 days'),('00000000-0000-0000-0000-000000000102','Столица • Архитектура','Europe/Moscow',now()-interval '1 day');
create table settings(mail boolean default true, catalog boolean default true);
insert into settings default values;
create table program(id uuid primary key, revision bigint, active boolean, data jsonb);
create table delivery(id uuid, recipient uuid, kind text, proposal uuid, attempts int default 0, delivered boolean default false, primary key(id,recipient));
create table attempt(id bigserial primary key, message uuid, success boolean, time timestamptz default now());
