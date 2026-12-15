create table fh_personal_access_token (
  id                            uuid not null,
  fk_person                     uuid not null,
  fk_organization               uuid,
  legacy                        boolean default false not null,
  when_expires                  timestamptz not null,
  when_last_used                timestamptz,
  when_revoked                  timestamptz,
  who_revoked                   uuid,
  when_created                  timestamptz not null,
  name                          varchar(100) not null,
  token_hash                    varchar(64) not null,
  token_hint                    varchar(12) not null,
  scope                         varchar(10) not null,
  last_used_ip                  varchar(45),
  constraint ck_fh_personal_access_token_scope check ( scope in ('READ','FULL')),
  constraint idx_pat_hash unique (token_hash),
  constraint pk_fh_personal_access_token primary key (id)
);

-- foreign keys and indices
create index ix_fh_personal_access_token_fk_person on fh_personal_access_token (fk_person);
alter table fh_personal_access_token add constraint fk_fh_personal_access_token_fk_person foreign key (fk_person) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_personal_access_token_fk_organization on fh_personal_access_token (fk_organization);
alter table fh_personal_access_token add constraint fk_fh_personal_access_token_fk_organization foreign key (fk_organization) references fh_organization (id) on delete restrict on update restrict;

create index if not exists idx_pat_person_expires on fh_personal_access_token (fk_person,when_expires);
create index if not exists idx_pat_expires on fh_personal_access_token (when_expires);
