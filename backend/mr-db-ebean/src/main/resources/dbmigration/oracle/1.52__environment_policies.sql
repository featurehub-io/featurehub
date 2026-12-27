-- apply changes
create table fh_env_policy (
  id                            varchar2(40) not null,
  fk_portfolio_id               varchar2(40) not null,
  name                          varchar2(60) not null,
  description                   varchar2(300),
  colour                        varchar2(10) not null,
  lock_default                  number(1) default 0 not null,
  retire_default                number(1) default 0 not null,
  ai_changes                    number(1) default 0 not null,
  delete_warning                number(1) default 0 not null,
  legacy_prod                   number(1) default 0 not null,
  fk_who_created                varchar2(40),
  fk_who_updated                varchar2(40),
  when_updated                  timestamp not null,
  when_created                  timestamp not null,
  version                       number(19) not null,
  constraint ck_fh_env_policy_colour check ( colour in ('SLATE','RED','ORANGE','AMBER','GREEN','TEAL','BLUE','VIOLET','PINK','BROWN')),
  constraint idx_env_policy_name unique (fk_portfolio_id,name),
  constraint pk_fh_env_policy primary key (id)
);

create table fh_env_policy_hist (
  id                            varchar2(40) not null,
  fk_portfolio_id               varchar2(40) not null,
  policy_id                     varchar2(40) not null,
  policy_version                number(19) not null,
  change_type                   varchar2(10) not null,
  name                          varchar2(60) not null,
  description                   varchar2(300),
  colour                        varchar2(10) not null,
  lock_default                  number(1) default 0 not null,
  retire_default                number(1) default 0 not null,
  ai_changes                    number(1) default 0 not null,
  delete_warning                number(1) default 0 not null,
  legacy_prod                   number(1) default 0 not null,
  fk_who_changed                varchar2(40),
  when_changed                  timestamp not null,
  constraint ck_fh_nv_plcy_hst_chng_typ check ( change_type in ('CREATED','UPDATED','DELETED')),
  constraint ck_fh_env_policy_hist_colour check ( colour in ('SLATE','RED','ORANGE','AMBER','GREEN','TEAL','BLUE','VIOLET','PINK','BROWN')),
  constraint pk_fh_env_policy_hist primary key (id)
);

-- apply alter tables
alter table fh_environment add fk_env_policy_id varchar2(40);
alter table fh_portfolio add fk_prod_policy_id varchar2(40);
-- foreign keys and indices
create index ix_fh_nv_plcy_fk_prtfl_d on fh_env_policy (fk_portfolio_id);
alter table fh_env_policy add constraint fk_fh_nv_plcy_fk_prtfl_d foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade;

create index ix_fh_nv_plcy_fk_wh_crtd on fh_env_policy (fk_who_created);
alter table fh_env_policy add constraint fk_fh_nv_plcy_fk_wh_crtd foreign key (fk_who_created) references fh_person (id) on delete set null;

create index ix_fh_nv_plcy_fk_wh_pdtd on fh_env_policy (fk_who_updated);
alter table fh_env_policy add constraint fk_fh_nv_plcy_fk_wh_pdtd foreign key (fk_who_updated) references fh_person (id) on delete set null;

create index ix_fh_nv_plcy_hst_fk_prtfl_d on fh_env_policy_hist (fk_portfolio_id);
alter table fh_env_policy_hist add constraint fk_fh_nv_plcy_hst_fk_prtfl_d foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade;

create index ix_fh_nv_plcy_hst_fk_wh_chngd on fh_env_policy_hist (fk_who_changed);
alter table fh_env_policy_hist add constraint fk_fh_nv_plcy_hst_fk_wh_chngd foreign key (fk_who_changed) references fh_person (id) on delete set null;

create index ix_fh_nvrnmnt_fk_nv_plcy_d on fh_environment (fk_env_policy_id);
alter table fh_environment add constraint fk_fh_nvrnmnt_fk_nv_plcy_d foreign key (fk_env_policy_id) references fh_env_policy (id) on delete set null;

create index ix_fh_prtfl_fk_prd_plcy_d on fh_portfolio (fk_prod_policy_id);
alter table fh_portfolio add constraint fk_fh_prtfl_fk_prd_plcy_d foreign key (fk_prod_policy_id) references fh_env_policy (id) on delete set null;

create index idx_env_policy_hist_policy on fh_env_policy_hist (policy_id);

-- each portfolio's first policies, and the production one for its production environments
insert into fh_after_mig_job(id, completed, job_name) values (8, 0, 'environment-policies');
