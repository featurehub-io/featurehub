-- apply changes
create table fh_scim_token (
  id                            varchar(40) not null,
  fk_organization               varchar(40) not null,
  name                          varchar(100) not null,
  token_hash                    varchar(64) not null,
  token_hint                    varchar(12) not null,
  who_created                   varchar(40),
  when_expires                  datetime(6) not null,
  when_last_used                datetime(6),
  last_used_ip                  varchar(45),
  when_revoked                  datetime(6),
  who_revoked                   varchar(40),
  org_epoch                     bigint default 0 not null,
  when_created                  datetime(6) not null,
  constraint idx_scim_token_hash unique (token_hash),
  constraint pk_fh_scim_token primary key (id)
);

-- apply alter tables
-- externalId is case exact (RFC 7643), so it is compared as written, not with the default case-insensitive collation
alter table fh_person add column external_id varchar(200) character set utf8mb4 collate utf8mb4_bin;
-- apply post alter
alter table fh_person add constraint idx_person_external_id unique  (external_id);
-- foreign keys and indices
create index ix_fh_scim_token_fk_organization on fh_scim_token (fk_organization);
alter table fh_scim_token add constraint fk_fh_scim_token_fk_organization foreign key (fk_organization) references fh_organization (id) on delete restrict on update restrict;

create index idx_scim_token_org on fh_scim_token (fk_organization,when_expires);
