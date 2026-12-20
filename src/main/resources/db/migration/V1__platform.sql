create table permission(id bigserial primary key, subject uuid not null, edition uuid not null, authority text not null, unique(subject,edition,authority));
insert into permission(subject,edition,authority)
select lpad(u::text,32,'0')::uuid,lpad(e::text,32,'0')::uuid,r from (values
(1,101,'speaker'),(1,102,'speaker'),(2,101,'speaker'),(2,102,'speaker'),
(3,101,'reviewer'),(4,101,'reviewer'),(5,101,'reviewer'),(6,101,'chair'),
(7,101,'speaker'),(7,101,'reviewer'),(8,102,'chair'),(9,101,'operator'),
(3,102,'reviewer'),(4,102,'reviewer'),(5,102,'reviewer'),(10,101,'speaker')) t(u,e,r);
create table idempotency_record(scope text primary key, hash text not null, result jsonb not null);
create table inbox(consumer text,message_id uuid,primary key(consumer,message_id));
create table outbox(id bigserial primary key, body jsonb not null, sent_at timestamptz);
create index pending on outbox(id) where sent_at is null;
create table audit(id bigserial primary key, actor text, action text, correlation text, created_at timestamptz default now());
