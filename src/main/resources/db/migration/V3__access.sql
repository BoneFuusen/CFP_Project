create table access_version (singleton boolean primary key default true check(singleton), revision bigint not null);
insert into access_version(revision) values (0);
create table synced_subject(subject uuid primary key);
