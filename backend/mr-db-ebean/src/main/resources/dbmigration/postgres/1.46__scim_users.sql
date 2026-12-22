-- apply changes
create table fh_scim_token (
  id                            uuid not null,
  fk_organization               uuid not null,
  who_created                   uuid,
  when_expires                  timestamptz not null,
  when_last_used                timestamptz,
  when_revoked                  timestamptz,
  who_revoked                   uuid,
  org_epoch                     bigint default 0 not null,
  when_created                  timestamptz not null,
  name                          varchar(100) not null,
  token_hash                    varchar(64) not null,
  token_hint                    varchar(12) not null,
  last_used_ip                  varchar(45),
  constraint idx_scim_token_hash unique (token_hash),
  constraint pk_fh_scim_token primary key (id)
);

-- apply alter tables
alter table fh_person add column if not exists external_id varchar(200);
-- apply post alter
alter table fh_person add constraint idx_person_external_id unique  (external_id);
-- foreign keys and indices
create index ix_fh_scim_token_fk_organization on fh_scim_token (fk_organization);
alter table fh_scim_token add constraint fk_fh_scim_token_fk_organization foreign key (fk_organization) references fh_organization (id) on delete restrict on update restrict;

create index if not exists idx_scim_token_org on fh_scim_token (fk_organization,when_expires);
