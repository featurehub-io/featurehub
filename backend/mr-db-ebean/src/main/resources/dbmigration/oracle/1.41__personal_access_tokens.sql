create table fh_personal_access_token (
  id                            varchar2(40) not null,
  fk_person                     varchar2(40) not null,
  fk_organization               varchar2(40),
  name                          varchar2(100 char) not null,
  token_hash                    varchar2(64) not null,
  token_hint                    varchar2(12) not null,
  scope                         varchar2(10) not null,
  legacy                        number(1) default 0 not null,
  when_expires                  timestamp not null,
  when_last_used                timestamp,
  last_used_ip                  varchar2(45),
  when_revoked                  timestamp,
  who_revoked                   varchar2(40),
  when_created                  timestamp not null,
  constraint ck_fh_prsnl_ccss_tkn_scp check ( scope in ('READ','FULL')),
  constraint idx_pat_hash unique (token_hash),
  constraint pk_fh_personal_access_token primary key (id)
);

-- foreign keys and indices
create index ix_fh_prsnl_ccss_tkn_fk_prsn on fh_personal_access_token (fk_person);
alter table fh_personal_access_token add constraint fk_fh_prsnl_ccss_tkn_fk_prsn foreign key (fk_person) references fh_person (id);

create index ix_fh_prsnl_ccss_tkn_fk_rgnztn on fh_personal_access_token (fk_organization);
alter table fh_personal_access_token add constraint fk_fh_prsnl_ccss_tkn_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

create index idx_pat_person_expires on fh_personal_access_token (fk_person,when_expires);
create index idx_pat_expires on fh_personal_access_token (when_expires);
