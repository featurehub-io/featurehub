-- apply changes
create table fh_scim_token (
  id                            varchar2(40) not null,
  fk_organization               varchar2(40) not null,
  name                          varchar2(100) not null,
  token_hash                    varchar2(64) not null,
  token_hint                    varchar2(12) not null,
  who_created                   varchar2(40),
  when_expires                  timestamp not null,
  when_last_used                timestamp,
  last_used_ip                  varchar2(45),
  when_revoked                  timestamp,
  who_revoked                   varchar2(40),
  org_epoch                     number(19) default 0 not null,
  when_created                  timestamp not null,
  constraint idx_scim_token_hash unique (token_hash),
  constraint pk_fh_scim_token primary key (id)
);

-- apply alter tables
alter table fh_person add external_id varchar2(200);
-- apply post alter
-- a unique index, as Oracle indexes no row whose external_id is null, so any number of people may have none
create unique index idx_person_external_id on fh_person (external_id);
-- foreign keys and indices
create index ix_fh_scm_tkn_fk_rgnztn on fh_scim_token (fk_organization);
alter table fh_scim_token add constraint fk_fh_scm_tkn_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

create index idx_scim_token_org on fh_scim_token (fk_organization,when_expires);
