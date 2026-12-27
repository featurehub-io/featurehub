-- apply changes
create table fh_env_policy (
  id                            varchar(40) not null,
  fk_portfolio_id               varchar(40) not null,
  name                          varchar(60) not null,
  description                   varchar(300),
  colour                        varchar(10) not null,
  lock_default                  tinyint(1) default 0 not null,
  retire_default                tinyint(1) default 0 not null,
  ai_changes                    tinyint(1) default 0 not null,
  delete_warning                tinyint(1) default 0 not null,
  legacy_prod                   tinyint(1) default 0 not null,
  fk_who_created                varchar(40),
  fk_who_updated                varchar(40),
  when_updated                  datetime(6) not null,
  when_created                  datetime(6) not null,
  version                       bigint not null,
  constraint idx_env_policy_name unique (fk_portfolio_id,name),
  constraint pk_fh_env_policy primary key (id)
);

create table fh_env_policy_hist (
  id                            varchar(40) not null,
  fk_portfolio_id               varchar(40) not null,
  policy_id                     varchar(40) not null,
  policy_version                bigint not null,
  change_type                   varchar(10) not null,
  name                          varchar(60) not null,
  description                   varchar(300),
  colour                        varchar(10) not null,
  lock_default                  tinyint(1) default 0 not null,
  retire_default                tinyint(1) default 0 not null,
  ai_changes                    tinyint(1) default 0 not null,
  delete_warning                tinyint(1) default 0 not null,
  legacy_prod                   tinyint(1) default 0 not null,
  fk_who_changed                varchar(40),
  when_changed                  datetime(6) not null,
  constraint pk_fh_env_policy_hist primary key (id)
);

-- apply alter tables
alter table fh_environment add column fk_env_policy_id varchar(40);
alter table fh_portfolio add column fk_prod_policy_id varchar(40);
-- foreign keys and indices
create index ix_fh_env_policy_fk_portfolio_id on fh_env_policy (fk_portfolio_id);
alter table fh_env_policy add constraint fk_fh_env_policy_fk_portfolio_id foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade on update restrict;

create index ix_fh_env_policy_fk_who_created on fh_env_policy (fk_who_created);
alter table fh_env_policy add constraint fk_fh_env_policy_fk_who_created foreign key (fk_who_created) references fh_person (id) on delete set null on update restrict;

create index ix_fh_env_policy_fk_who_updated on fh_env_policy (fk_who_updated);
alter table fh_env_policy add constraint fk_fh_env_policy_fk_who_updated foreign key (fk_who_updated) references fh_person (id) on delete set null on update restrict;

create index ix_fh_env_policy_hist_fk_portfolio_id on fh_env_policy_hist (fk_portfolio_id);
alter table fh_env_policy_hist add constraint fk_fh_env_policy_hist_fk_portfolio_id foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade on update restrict;

create index ix_fh_env_policy_hist_fk_who_changed on fh_env_policy_hist (fk_who_changed);
alter table fh_env_policy_hist add constraint fk_fh_env_policy_hist_fk_who_changed foreign key (fk_who_changed) references fh_person (id) on delete set null on update restrict;

create index ix_fh_environment_fk_env_policy_id on fh_environment (fk_env_policy_id);
alter table fh_environment add constraint fk_fh_environment_fk_env_policy_id foreign key (fk_env_policy_id) references fh_env_policy (id) on delete set null on update restrict;

create index ix_fh_portfolio_fk_prod_policy_id on fh_portfolio (fk_prod_policy_id);
alter table fh_portfolio add constraint fk_fh_portfolio_fk_prod_policy_id foreign key (fk_prod_policy_id) references fh_env_policy (id) on delete set null on update restrict;

create index idx_env_policy_hist_policy on fh_env_policy_hist (policy_id);

-- each portfolio's first policies, and the production one for its production environments
insert into fh_after_mig_job(id, completed, job_name) values (8, 0, 'environment-policies');
