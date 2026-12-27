-- apply changes
create table fh_env_policy (
  id                            uuid not null,
  fk_portfolio_id               uuid not null,
  lock_default                  boolean default false not null,
  retire_default                boolean default false not null,
  ai_changes                    boolean default false not null,
  delete_warning                boolean default false not null,
  legacy_prod                   boolean default false not null,
  fk_who_created                uuid,
  fk_who_updated                uuid,
  when_updated                  timestamp not null,
  when_created                  timestamp not null,
  version                       bigint not null,
  name                          varchar(60) not null,
  description                   varchar(300),
  colour                        varchar(10) not null,
  constraint ck_fh_env_policy_colour check ( colour in ('SLATE','RED','ORANGE','AMBER','GREEN','TEAL','BLUE','VIOLET','PINK','BROWN')),
  constraint idx_env_policy_name unique (fk_portfolio_id,name),
  constraint pk_fh_env_policy primary key (id)
);

create table fh_env_policy_hist (
  id                            uuid not null,
  fk_portfolio_id               uuid not null,
  policy_id                     uuid not null,
  policy_version                bigint not null,
  lock_default                  boolean default false not null,
  retire_default                boolean default false not null,
  ai_changes                    boolean default false not null,
  delete_warning                boolean default false not null,
  legacy_prod                   boolean default false not null,
  fk_who_changed                uuid,
  when_changed                  timestamptz not null,
  change_type                   varchar(10) not null,
  name                          varchar(60) not null,
  description                   varchar(300),
  colour                        varchar(10) not null,
  constraint ck_fh_env_policy_hist_change_type check ( change_type in ('CREATED','UPDATED','DELETED')),
  constraint ck_fh_env_policy_hist_colour check ( colour in ('SLATE','RED','ORANGE','AMBER','GREEN','TEAL','BLUE','VIOLET','PINK','BROWN')),
  constraint pk_fh_env_policy_hist primary key (id)
);

-- apply alter tables
alter table fh_environment add column if not exists fk_env_policy_id uuid;
alter table fh_portfolio add column if not exists fk_prod_policy_id uuid;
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

create index if not exists idx_env_policy_hist_policy on fh_env_policy_hist (policy_id);

-- each portfolio's first policies, and the production one for its production environments
insert into fh_after_mig_job(id, completed, job_name) values (8, false, 'environment-policies');
