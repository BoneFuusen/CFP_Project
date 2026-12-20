alter table catalog add column organizer uuid references account;
alter table catalog add column venue text not null default 'Онлайн';
alter table catalog add column description text not null default 'Открытая конференция для ИТ-специалистов';
alter table catalog add column starts timestamptz not null default now()+interval '60 days';
alter table catalog add column capacity int not null default 500 check(capacity>0);
alter table catalog add column price int not null default 0 check(price>=0);
create table booking (
 id uuid primary key, edition uuid references catalog not null, participant uuid references account not null,
 amount int not null, status text not null check(status in ('RESERVED','ISSUED','CANCELLED','REFUNDED','CHECKED_IN','EXPIRED')),
 created timestamptz not null default now(), expires timestamptz not null default now()+interval '15 minutes'
);
create unique index one_ticket on booking(edition,participant) where status in ('RESERVED','ISSUED','CHECKED_IN');
create table speaker_plan (
 proposal uuid primary key references program, room text, begins timestamptz, published boolean default false,
 curator text not null default '', rehearsal timestamptz, material text not null default ''
);
create table inbox_notice (
 id bigserial primary key, recipient uuid not null, message text not null, created timestamptz default now()
);
