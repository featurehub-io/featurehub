-- apply changes
create table fh_env_label_link (
  fk_environment_id             uuid not null,
  fk_label_id                   uuid not null,
  constraint pk_fh_env_label_link primary key (fk_environment_id,fk_label_id)
);

create table fh_env_label (
  id                            uuid not null,
  fk_portfolio_id               uuid not null,
  lock_default                  boolean,
  retire_default                boolean,
  legacy_prod                   boolean default false not null,
  fk_who_created                uuid,
  fk_who_updated                uuid,
  when_updated                  timestamp not null,
  when_created                  timestamp not null,
  version                       bigint not null,
  name                          varchar(60) not null,
  description                   varchar(300),
  mcp_writes                    varchar(7),
  constraint ck_fh_env_label_mcp_writes check ( mcp_writes in ('ALLOW','CONFIRM','DENY')),
  constraint idx_env_label_name unique (fk_portfolio_id,name),
  constraint pk_fh_env_label primary key (id)
);

create table fh_env_label_hist (
  id                            uuid not null,
  fk_portfolio_id               uuid not null,
  label_id                      uuid not null,
  label_version                 bigint not null,
  lock_default                  boolean,
  retire_default                boolean,
  legacy_prod                   boolean default false not null,
  fk_who_changed                uuid,
  when_changed                  timestamptz not null,
  change_type                   varchar(10) not null,
  name                          varchar(60) not null,
  description                   varchar(300),
  mcp_writes                    varchar(7),
  constraint ck_fh_env_label_hist_change_type check ( change_type in ('CREATED','UPDATED','DELETED')),
  constraint ck_fh_env_label_hist_mcp_writes check ( mcp_writes in ('ALLOW','CONFIRM','DENY')),
  constraint pk_fh_env_label_hist primary key (id)
);

-- apply alter tables
alter table fh_portfolio add column if not exists fk_prod_label_id uuid;
-- foreign keys and indices
create index ix_fh_env_label_link_fh_environment on fh_env_label_link (fk_environment_id);
alter table fh_env_label_link add constraint fk_fh_env_label_link_fh_environment foreign key (fk_environment_id) references fh_environment (id) on delete restrict on update restrict;

create index ix_fh_env_label_link_fh_env_label on fh_env_label_link (fk_label_id);
alter table fh_env_label_link add constraint fk_fh_env_label_link_fh_env_label foreign key (fk_label_id) references fh_env_label (id) on delete restrict on update restrict;

create index ix_fh_env_label_fk_portfolio_id on fh_env_label (fk_portfolio_id);
alter table fh_env_label add constraint fk_fh_env_label_fk_portfolio_id foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade on update restrict;

create index ix_fh_env_label_fk_who_created on fh_env_label (fk_who_created);
alter table fh_env_label add constraint fk_fh_env_label_fk_who_created foreign key (fk_who_created) references fh_person (id) on delete set null on update restrict;

create index ix_fh_env_label_fk_who_updated on fh_env_label (fk_who_updated);
alter table fh_env_label add constraint fk_fh_env_label_fk_who_updated foreign key (fk_who_updated) references fh_person (id) on delete set null on update restrict;

create index ix_fh_env_label_hist_fk_portfolio_id on fh_env_label_hist (fk_portfolio_id);
alter table fh_env_label_hist add constraint fk_fh_env_label_hist_fk_portfolio_id foreign key (fk_portfolio_id) references fh_portfolio (id) on delete cascade on update restrict;

create index ix_fh_env_label_hist_fk_who_changed on fh_env_label_hist (fk_who_changed);
alter table fh_env_label_hist add constraint fk_fh_env_label_hist_fk_who_changed foreign key (fk_who_changed) references fh_person (id) on delete set null on update restrict;

create index ix_fh_portfolio_fk_prod_label_id on fh_portfolio (fk_prod_label_id);
alter table fh_portfolio add constraint fk_fh_portfolio_fk_prod_label_id foreign key (fk_prod_label_id) references fh_env_label (id) on delete set null on update restrict;

create index if not exists idx_env_label_hist_label on fh_env_label_hist (label_id);

-- the built-in production label for each portfolio, given to its production environments
insert into fh_after_mig_job(id, completed, job_name) values (8, false, 'environment-production-labels');
