create table account (
 id uuid primary key,
 email text not null unique,
 display_name text not null,
 password_hash text not null,
 created_at timestamptz not null default now()
);
create table login_session (
 id uuid primary key,
 subject uuid not null,
 expires_at timestamptz not null,
 demo boolean not null
);
create index sessions_expiry on login_session(expires_at);
create function permissions_changed() returns trigger language plpgsql as $$
begin
 update access_version set revision=revision+1;
 return null;
end $$;
create trigger access_changed after insert or update or delete on permission
for each statement execute function permissions_changed();
