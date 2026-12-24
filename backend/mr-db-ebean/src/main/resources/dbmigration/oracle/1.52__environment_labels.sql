-- apply changes
create table fh_env_label_link (
  fk_environment_id             varchar2(40) not null,
  fk_label_id                   varchar2(40) not null,
  constraint pk_fh_env_label_link primary key (fk_environment_id,fk_label_id)
);

create table fh_env_label (
  id                            varchar2(40) not null,
  fk_portfolio_id               varchar2(40) not null,
  name                          varchar2(60) not null,
  description                   varchar2(300),
  lock_default                  number(1),
  retire_default                number(1),
  mcp_writes                    varchar2(7),
  legacy_prod                   number(1) default 0 not null,
  fk_who_created                varchar2(40),
  fk_who_updated                varchar2(40),
  when_updated                  timestamp not null,
  when_created                  timestamp not null,
  version                       number(19) not null,
  constraint ck_fh_env_label_mcp_writes check ( mcp_writes in ('ALLOW','CONFIRM','DENY')),
  constraint idx_env_label_name unique (fk_portfolio_id,name),
  constraint pk_fh_env_label primary key (id)
);

create table fh_env_label_hist (
  id                            varchar2(40) not null,
  fk_portfolio_id               varchar2(40) not null,
  label_id                      varchar2(40) not null,
  label_version                 number(19) not null,
  change_type                   varchar2(10) not null,
  name                          varchar2(60) not null,
  description                   varchar2(300),
  lock_default                  number(1),
  retire_default                number(1),
  legacy_prod                   number(1) default 0 not null,
  mcp_writes                    varchar2(7),
  fk_who_changed                varchar2(40),
  when_changed                  timestamp not null,
  constraint ck_fh_nv_lbl_hst_chng_typ check ( change_type in ('CREATED','UPDATED','DELETED')),
  constraint ck_fh_nv_lbl_hst_mcp_wrts check ( mcp_writes in ('ALLOW','CONFIRM','DENY')),
  constraint pk_fh_env_label_hist primary key (id)
);

-- apply alter tables
alter table fh_portfolio add fk_prod_label_id varchar2(40);
-- foreign keys and indices
create index ix_fh_nv_lbl_lnk_fh_nvrnmnt on fh_env_label_link (fk_environment_id);
alter table fh_env_label_link add constraint fk_fh_nv_lbl_lnk_fh_nvrnmnt foreign key (fk_environment_id) references fh_environment (id);

create index ix_fh_nv_lbl_lnk_fh_nv_lbl on fh_env_label_link (fk_label_id);
alter table fh_env_label_link add constraint fk_fh_nv_lbl_lnk_fh_nv_lbl foreign key (fk_label_id) references fh_env_label (id);

create index ix_fh_nv_lbl_fk_prtfl_d on fh_env_label (fk_portfolio_id);
alter table fh_env_label add constraint fk_fh_nv_lbl_fk_prtfl_d foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade;

create index ix_fh_env_label_fk_who_created on fh_env_label (fk_who_created);
alter table fh_env_label add constraint fk_fh_env_label_fk_who_created foreign key (fk_who_created) references fh_person (id) on delete set null;

create index ix_fh_env_label_fk_who_updated on fh_env_label (fk_who_updated);
alter table fh_env_label add constraint fk_fh_env_label_fk_who_updated foreign key (fk_who_updated) references fh_person (id) on delete set null;

create index ix_fh_nv_lbl_hst_fk_prtfl_d on fh_env_label_hist (fk_portfolio_id);
alter table fh_env_label_hist add constraint fk_fh_nv_lbl_hst_fk_prtfl_d foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade;

create index ix_fh_nv_lbl_hst_fk_wh_chngd on fh_env_label_hist (fk_who_changed);
alter table fh_env_label_hist add constraint fk_fh_nv_lbl_hst_fk_wh_chngd foreign key (fk_who_changed) references fh_person (id) on delete set null;

create index ix_fh_prtfl_fk_prd_lbl_d on fh_portfolio (fk_prod_label_id);
alter table fh_portfolio add constraint fk_fh_prtfl_fk_prd_lbl_d foreign key (fk_prod_label_id) references fh_env_label (id) on delete set null;

create index idx_env_label_hist_label on fh_env_label_hist (label_id);

-- the built-in production label for each portfolio, given to its production environments
insert into fh_after_mig_job(id, completed, job_name) values (8, 0, 'environment-production-labels');
