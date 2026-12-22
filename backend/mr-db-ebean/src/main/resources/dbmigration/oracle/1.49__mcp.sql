-- apply changes
create table fh_mcp_access_group (
  id                            varchar2(40) not null,
  fk_organization               varchar2(40) not null,
  fk_group                      varchar2(40) not null,
  max_scope                     varchar2(20) not null,
  who_created                   varchar2(40),
  when_created                  timestamp not null,
  constraint idx_mcp_access_group unique (fk_group),
  constraint pk_fh_mcp_access_group primary key (id)
);

create table fh_mcp_auth_code (
  code_hash                     varchar2(64) not null,
  fk_person                     varchar2(40) not null,
  fk_organization               varchar2(40) not null,
  client_id                     varchar2(2000) not null,
  client_name                   varchar2(200) not null,
  client_identifier             varchar2(2000),
  redirect_host                 varchar2(255) not null,
  redirect_verified             number(1) default 0 not null,
  redirect_uri                  varchar2(2000) not null,
  code_challenge                varchar2(128) not null,
  resource                      varchar2(2000),
  scopes                        varchar2(100) not null,
  login_provider                varchar2(100) not null,
  when_authenticated            timestamp not null,
  when_expires                  timestamp not null,
  when_redeemed                 timestamp,
  session_id                    varchar2(40),
  constraint pk_fh_mcp_auth_code primary key (code_hash)
);

create table fh_mcp_pending_request (
  id                            varchar2(40) not null,
  fk_organization               varchar2(40) not null,
  client_id                     varchar2(2000) not null,
  client_name                   varchar2(200) not null,
  client_identifier             varchar2(2000),
  redirect_host                 varchar2(255) not null,
  redirect_verified             number(1) default 0 not null,
  redirect_uri                  varchar2(2000) not null,
  code_challenge                varchar2(128) not null,
  scopes                        varchar2(100) not null,
  state                         varchar2(1000),
  resource                      varchar2(2000),
  login_nonce                   varchar2(100),
  saml_request_id               varchar2(255),
  person_id                     varchar2(40),
  login_provider                varchar2(100),
  when_authenticated            timestamp,
  consent_token_hash            varchar2(64),
  when_expires                  timestamp not null,
  when_completed                timestamp,
  when_created                  timestamp not null,
  constraint pk_fh_mcp_pending_request primary key (id)
);

create table fh_mcp_retired_refresh (
  refresh_hash                  varchar2(64) not null,
  session_id                    varchar2(40) not null,
  when_retired                  timestamp not null,
  constraint pk_fh_mcp_retired_refresh primary key (refresh_hash)
);

create table fh_mcp_session (
  id                            varchar2(40) not null,
  fk_person                     varchar2(40) not null,
  fk_organization               varchar2(40) not null,
  client_id                     varchar2(2000) not null,
  client_name                   varchar2(200) not null,
  client_identifier             varchar2(2000),
  redirect_host                 varchar2(255) not null,
  redirect_verified             number(1) default 0 not null,
  scopes                        varchar2(100) not null,
  login_provider                varchar2(100) not null,
  when_authenticated            timestamp not null,
  access_token_hash             varchar2(64) not null,
  access_expires_at             timestamp not null,
  previous_access_hash          varchar2(64),
  previous_access_until         timestamp,
  refresh_token_hash            varchar2(64) not null,
  previous_refresh_hash         varchar2(64),
  previous_refresh_until        timestamp,
  rotation                      number(10) default 0 not null,
  hard_expires_at               timestamp not null,
  when_last_used                timestamp,
  last_used_ip                  varchar2(45),
  when_revoked                  timestamp,
  who_revoked                   varchar2(40),
  revoke_reason                 varchar2(30),
  org_epoch                     number(19) default 0 not null,
  member_epoch                  number(19) default 0 not null,
  when_created                  timestamp not null,
  constraint idx_mcp_session_access unique (access_token_hash),
  constraint idx_mcp_session_refresh unique (refresh_token_hash),
  constraint pk_fh_mcp_session primary key (id)
);

create table fh_mcp_signing_key (
  key_id                        varchar2(40) not null,
  secret                        varchar2(100) not null,
  when_created                  timestamp not null,
  constraint pk_fh_mcp_signing_key primary key (key_id)
);

-- foreign keys and indices
alter table fh_mcp_access_group add constraint fk_fh_mcp_ccss_grp_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

alter table fh_mcp_access_group add constraint fk_fh_mcp_ccss_grp_fk_grp foreign key (fk_group) references fh_group (id) on delete cascade;

create index ix_fh_mcp_auth_code_fk_person on fh_mcp_auth_code (fk_person);
alter table fh_mcp_auth_code add constraint fk_fh_mcp_auth_code_fk_person foreign key (fk_person) references fh_person (id);

create index ix_fh_mcp_th_cd_fk_rgnztn on fh_mcp_auth_code (fk_organization);
alter table fh_mcp_auth_code add constraint fk_fh_mcp_th_cd_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

create index ix_fh_mcp_pndng_rqst_fk_rgnztn on fh_mcp_pending_request (fk_organization);
alter table fh_mcp_pending_request add constraint fk_fh_mcp_pndng_rqst_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

create index ix_fh_mcp_session_fk_person on fh_mcp_session (fk_person);
alter table fh_mcp_session add constraint fk_fh_mcp_session_fk_person foreign key (fk_person) references fh_person (id);

create index ix_fh_mcp_sssn_fk_rgnztn on fh_mcp_session (fk_organization);
alter table fh_mcp_session add constraint fk_fh_mcp_sssn_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

create index idx_mcp_access_group_org on fh_mcp_access_group (fk_organization);
create index idx_mcp_auth_code_expires on fh_mcp_auth_code (when_expires);
create index idx_mcp_pending_expires on fh_mcp_pending_request (when_expires);
create index idx_mcp_pending_nonce on fh_mcp_pending_request (login_nonce);
create index idx_mcp_pending_saml on fh_mcp_pending_request (saml_request_id);
create index idx_mcp_session_prev_access on fh_mcp_session (previous_access_hash);
create index idx_mcp_session_prev_refresh on fh_mcp_session (previous_refresh_hash);
create index idx_mcp_session_person on fh_mcp_session (fk_person,hard_expires_at);
create index idx_mcp_session_expires on fh_mcp_session (hard_expires_at);
create index idx_mcp_retired_refresh_session on fh_mcp_retired_refresh (session_id);
