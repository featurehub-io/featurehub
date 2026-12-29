-- apply changes
create table fh_sched_rollout (
  id                            varchar(40) not null,
  fk_environment_id             varchar(40) not null,
  fk_organization_id            varchar(40) not null,
  name                          varchar(120) not null,
  description                   varchar(1000),
  time_zone                     varchar(60) not null,
  status                        varchar(30) not null,
  paused_at                     datetime(6),
  pause_reason                  varchar(30),
  fk_owner                      varchar(40) not null,
  fk_created_by                 varchar(40) not null,
  fk_enabled_by                 varchar(40),
  fk_who_updated                varchar(40),
  fk_copied_from                varchar(40),
  fk_upstream                   varchar(40),
  config_revision               bigint not null,
  upstream_revision             bigint,
  position_at                   datetime(6),
  generation                    bigint not null,
  run_revision                  bigint not null,
  change_count                  bigint not null,
  enabled_at                    datetime(6),
  completed_at                  datetime(6),
  cancelled_at                  datetime(6),
  archived_at                   datetime(6),
  archive_reason                varchar(30),
  status_when_archived          varchar(30),
  unarchived_at                 datetime(6),
  problems                      longtext,
  notice_events                 varchar(100),
  notices_due                   datetime(6),
  fk_relock_by                  varchar(40),
  when_updated                  datetime(6) not null,
  when_created                  datetime(6) not null,
  version                       bigint not null,
  constraint pk_fh_sched_rollout primary key (id)
);

create table fh_sched_rollout_change (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_fv_id                      varchar(40) not null,
  fk_tick_id                    varchar(40),
  change_no                     bigint not null,
  phase                         varchar(10) not null,
  target_id                     varchar(40),
  change_kind                   varchar(30) not null,
  field                         varchar(20),
  before_v                      longtext,
  after_v                       longtext,
  fv_version                    bigint,
  when_changed                  datetime(6) not null,
  undone_at                     datetime(6),
  fk_undone_by                  varchar(40),
  constraint pk_fh_sched_rollout_change primary key (id)
);

create table fh_sched_rollout_editor (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_person_id                  varchar(40) not null,
  fk_added_by                   varchar(40),
  when_added                    datetime(6) not null,
  constraint idx_sched_ro_editor_unique unique (fk_rollout_id,fk_person_id),
  constraint pk_fh_sched_rollout_editor primary key (id)
);

create table fh_sched_rollout_fv (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_fv_id                      varchar(40) not null,
  live                          tinyint(1) default 0 not null,
  position_at                   datetime(6),
  constraint idx_sched_ro_fv_unique unique (fk_rollout_id,fk_fv_id),
  constraint pk_fh_sched_rollout_fv primary key (id)
);

create table fh_sched_rollout_log (
  id                            varchar(40) not null,
  fk_tick_id                    varchar(40),
  fk_step_back_id               varchar(40),
  fv_id                         varchar(40),
  target_id                     varchar(40),
  result                        varchar(40) not null,
  message                       varchar(500),
  fv_version                    bigint,
  when_logged                   datetime(6) not null,
  constraint idx_sched_ro_log_unique unique (fk_tick_id,target_id),
  constraint pk_fh_sched_rollout_log primary key (id)
);

create table fh_sched_rollout_own_hist (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  role_type                     varchar(10) not null,
  fk_from_person                varchar(40),
  fk_to_person                  varchar(40),
  fk_by_person                  varchar(40),
  reason                        varchar(40) not null,
  when_changed                  datetime(6) not null,
  constraint pk_fh_sched_rollout_own_hist primary key (id)
);

create table fh_sched_rollout_step (
  id                            varchar(40) not null,
  fk_target_id                  varchar(40) not null,
  at_point                      datetime(6) not null,
  changes                       longtext not null,
  upstream_point                datetime(6),
  constraint idx_sched_ro_step_unique unique (fk_target_id,at_point),
  constraint pk_fh_sched_rollout_step primary key (id)
);

create table fh_sched_rollout_step_back (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_who                        varchar(40) not null,
  when_started                  datetime(6) not null,
  when_finished                 datetime(6),
  from_at                       datetime(6),
  to_at                         datetime(6),
  claimed_by                    varchar(100),
  heartbeat_at                  datetime(6),
  status_before                 varchar(30) not null,
  overwrite_conflicts           longtext,
  outcome                       varchar(20),
  constraint pk_fh_sched_rollout_step_back primary key (id)
);

create table fh_sched_rollout_target (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_fv_id                      varchar(40) not null,
  target_type                   varchar(30) not null,
  strategy_ref                  varchar(100),
  strategy_name                 varchar(255),
  state                         varchar(20) not null,
  warning                       varchar(500),
  when_removed                  datetime(6),
  fk_upstream_target            varchar(40),
  constraint pk_fh_sched_rollout_target primary key (id)
);

create table fh_sched_rollout_tick (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_organization_id            varchar(40) not null,
  point_at                      datetime(6) not null,
  generation                    bigint not null,
  fire_at                       datetime(6) not null,
  tick_kind                     varchar(20) not null,
  run_no                        integer not null,
  claimed_by                    varchar(100),
  claimed_at                    datetime(6),
  first_claimed_at              datetime(6),
  done_at                       datetime(6),
  outcome                       varchar(30),
  undone_at                     datetime(6),
  constraint idx_sched_ro_tick_unique unique (fk_rollout_id,generation,point_at,run_no),
  constraint pk_fh_sched_rollout_tick primary key (id)
);

create table fh_sched_rollout_unlock (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_fv_id                      varchar(40) not null,
  fk_who_decided                varchar(40) not null,
  when_decided                  datetime(6) not null,
  relock_at_end                 tinyint(1) default 0 not null,
  unlocked_at                   datetime(6),
  constraint idx_sched_ro_unlock_unique unique (fk_rollout_id,fk_fv_id),
  constraint pk_fh_sched_rollout_unlock primary key (id)
);

create table fh_sched_rollout_up_hist (
  id                            varchar(40) not null,
  fk_rollout_id                 varchar(40) not null,
  fk_upstream                   varchar(40) not null,
  link_action                   varchar(10) not null,
  upstream_revision             bigint,
  fk_by_person                  varchar(40),
  when_done                     datetime(6) not null,
  summary                       longtext,
  constraint pk_fh_sched_rollout_up_hist primary key (id)
);

-- apply alter tables
alter table fh_fv_version add column rollout_id varchar(40);
alter table fh_fv_version add column rollout_point_at datetime(6);
alter table fh_fv_version add column rollout_step_back tinyint(1);
-- foreign keys and indices
create index ix_fh_sched_rollout_fk_environment_id on fh_sched_rollout (fk_environment_id);
alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_environment_id foreign key (fk_environment_id) references fh_environment (id) on delete restrict on update restrict;

alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_owner foreign key (fk_owner) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_fk_created_by on fh_sched_rollout (fk_created_by);
alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_created_by foreign key (fk_created_by) references fh_person (id) on delete restrict on update restrict;

alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_enabled_by foreign key (fk_enabled_by) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_fk_who_updated on fh_sched_rollout (fk_who_updated);
alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_who_updated foreign key (fk_who_updated) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_fk_copied_from on fh_sched_rollout (fk_copied_from);
alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_copied_from foreign key (fk_copied_from) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_fk_upstream on fh_sched_rollout (fk_upstream);
alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_upstream foreign key (fk_upstream) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_fk_relock_by on fh_sched_rollout (fk_relock_by);
alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_relock_by foreign key (fk_relock_by) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_change_fk_rollout_id on fh_sched_rollout_change (fk_rollout_id);
alter table fh_sched_rollout_change add constraint fk_fh_sched_rollout_change_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_change_fk_fv_id on fh_sched_rollout_change (fk_fv_id);

create index ix_fh_sched_rollout_change_fk_tick_id on fh_sched_rollout_change (fk_tick_id);
alter table fh_sched_rollout_change add constraint fk_fh_sched_rollout_change_fk_tick_id foreign key (fk_tick_id) references fh_sched_rollout_tick (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_change_fk_undone_by on fh_sched_rollout_change (fk_undone_by);
alter table fh_sched_rollout_change add constraint fk_fh_sched_rollout_change_fk_undone_by foreign key (fk_undone_by) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_editor_fk_rollout_id on fh_sched_rollout_editor (fk_rollout_id);
alter table fh_sched_rollout_editor add constraint fk_fh_sched_rollout_editor_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

alter table fh_sched_rollout_editor add constraint fk_fh_sched_rollout_editor_fk_person_id foreign key (fk_person_id) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_editor_fk_added_by on fh_sched_rollout_editor (fk_added_by);
alter table fh_sched_rollout_editor add constraint fk_fh_sched_rollout_editor_fk_added_by foreign key (fk_added_by) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_fv_fk_rollout_id on fh_sched_rollout_fv (fk_rollout_id);
alter table fh_sched_rollout_fv add constraint fk_fh_sched_rollout_fv_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_fv_fk_fv_id on fh_sched_rollout_fv (fk_fv_id);

create index ix_fh_sched_rollout_log_fk_tick_id on fh_sched_rollout_log (fk_tick_id);
alter table fh_sched_rollout_log add constraint fk_fh_sched_rollout_log_fk_tick_id foreign key (fk_tick_id) references fh_sched_rollout_tick (id) on delete restrict on update restrict;

alter table fh_sched_rollout_log add constraint fk_fh_sched_rollout_log_fk_step_back_id foreign key (fk_step_back_id) references fh_sched_rollout_step_back (id) on delete restrict on update restrict;

alter table fh_sched_rollout_own_hist add constraint fk_fh_sched_rollout_own_hist_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_own_hist_fk_from_person on fh_sched_rollout_own_hist (fk_from_person);
alter table fh_sched_rollout_own_hist add constraint fk_fh_sched_rollout_own_hist_fk_from_person foreign key (fk_from_person) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_own_hist_fk_to_person on fh_sched_rollout_own_hist (fk_to_person);
alter table fh_sched_rollout_own_hist add constraint fk_fh_sched_rollout_own_hist_fk_to_person foreign key (fk_to_person) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_own_hist_fk_by_person on fh_sched_rollout_own_hist (fk_by_person);
alter table fh_sched_rollout_own_hist add constraint fk_fh_sched_rollout_own_hist_fk_by_person foreign key (fk_by_person) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_step_fk_target_id on fh_sched_rollout_step (fk_target_id);
alter table fh_sched_rollout_step add constraint fk_fh_sched_rollout_step_fk_target_id foreign key (fk_target_id) references fh_sched_rollout_target (id) on delete restrict on update restrict;

alter table fh_sched_rollout_step_back add constraint fk_fh_sched_rollout_step_back_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_step_back_fk_who on fh_sched_rollout_step_back (fk_who);
alter table fh_sched_rollout_step_back add constraint fk_fh_sched_rollout_step_back_fk_who foreign key (fk_who) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_target_fk_rollout_id on fh_sched_rollout_target (fk_rollout_id);
alter table fh_sched_rollout_target add constraint fk_fh_sched_rollout_target_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_target_fk_fv_id on fh_sched_rollout_target (fk_fv_id);

create index ix_fh_sched_rollout_target_fk_upstream_target on fh_sched_rollout_target (fk_upstream_target);
alter table fh_sched_rollout_target add constraint fk_fh_sched_rollout_target_fk_upstream_target foreign key (fk_upstream_target) references fh_sched_rollout_target (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_tick_fk_rollout_id on fh_sched_rollout_tick (fk_rollout_id);
alter table fh_sched_rollout_tick add constraint fk_fh_sched_rollout_tick_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_unlock_fk_rollout_id on fh_sched_rollout_unlock (fk_rollout_id);
alter table fh_sched_rollout_unlock add constraint fk_fh_sched_rollout_unlock_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;


create index ix_fh_sched_rollout_unlock_fk_who_decided on fh_sched_rollout_unlock (fk_who_decided);
alter table fh_sched_rollout_unlock add constraint fk_fh_sched_rollout_unlock_fk_who_decided foreign key (fk_who_decided) references fh_person (id) on delete restrict on update restrict;

alter table fh_sched_rollout_up_hist add constraint fk_fh_sched_rollout_up_hist_fk_rollout_id foreign key (fk_rollout_id) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_up_hist_fk_upstream on fh_sched_rollout_up_hist (fk_upstream);
alter table fh_sched_rollout_up_hist add constraint fk_fh_sched_rollout_up_hist_fk_upstream foreign key (fk_upstream) references fh_sched_rollout (id) on delete restrict on update restrict;

create index ix_fh_sched_rollout_up_hist_fk_by_person on fh_sched_rollout_up_hist (fk_by_person);
alter table fh_sched_rollout_up_hist add constraint fk_fh_sched_rollout_up_hist_fk_by_person foreign key (fk_by_person) references fh_person (id) on delete restrict on update restrict;

create index idx_sched_ro_env on fh_sched_rollout (fk_environment_id,archived_at);
create index idx_sched_ro_status on fh_sched_rollout (status,archived_at);
create index idx_sched_ro_owner on fh_sched_rollout (fk_owner);
create index idx_sched_ro_enabler on fh_sched_rollout (fk_enabled_by);
create index idx_sched_ro_notices on fh_sched_rollout (notices_due);
create index idx_sched_ro_change_fv on fh_sched_rollout_change (fk_rollout_id,fk_fv_id);
create index idx_sched_ro_editor_person on fh_sched_rollout_editor (fk_person_id);
create index idx_sched_ro_fv_live on fh_sched_rollout_fv (fk_fv_id,live);
create index idx_sched_ro_log_back on fh_sched_rollout_log (fk_step_back_id);
create index idx_sched_ro_log_fv on fh_sched_rollout_log (fv_id);
create index idx_sched_ro_own_hist on fh_sched_rollout_own_hist (fk_rollout_id);
create index idx_sched_ro_step_back on fh_sched_rollout_step_back (fk_rollout_id);
create index idx_sched_ro_target_fv on fh_sched_rollout_target (fk_rollout_id,fk_fv_id);
create index idx_sched_ro_tick_due on fh_sched_rollout_tick (done_at,fire_at);
create index idx_sched_ro_unlock_fv on fh_sched_rollout_unlock (fk_fv_id);
create index idx_sched_ro_up_hist on fh_sched_rollout_up_hist (fk_rollout_id);
