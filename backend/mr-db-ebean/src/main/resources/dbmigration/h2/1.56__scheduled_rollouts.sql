-- apply changes
create table fh_sched_rollout (
  id                            uuid not null,
  fk_environment_id             uuid not null,
  fk_organization_id            uuid not null,
  name                          varchar(120) not null,
  description                   varchar(1000),
  time_zone                     varchar(60) not null,
  status                        varchar(30) not null,
  paused_at                     timestamp,
  pause_reason                  varchar(30),
  fk_owner                      uuid not null,
  fk_created_by                 uuid not null,
  fk_enabled_by                 uuid,
  fk_who_updated                uuid,
  fk_copied_from                uuid,
  fk_upstream                   uuid,
  config_revision               bigint not null,
  upstream_revision             bigint,
  position_at                   timestamp,
  generation                    bigint not null,
  run_revision                  bigint not null,
  change_count                  bigint not null,
  enabled_at                    timestamp,
  completed_at                  timestamp,
  cancelled_at                  timestamp,
  archived_at                   timestamp,
  archive_reason                varchar(30),
  status_when_archived          varchar(30),
  unarchived_at                 timestamp,
  problems                      clob,
  notice_events                 varchar(100),
  notices_due                   timestamp,
  fk_relock_by                  uuid,
  when_updated                  timestamp not null,
  when_created                  timestamp not null,
  version                       bigint not null,
  constraint ck_fh_sched_rollout_status check ( status in ('DRAFT','SCHEDULED','RUNNING','PAUSED','STEPPING_BACK','STEP_BACK_INCOMPLETE','COMPLETED','CANCELLED')),
  constraint ck_fh_sched_rollout_pause_reason check ( pause_reason in ('USER','MISSED_TICKS','NO_PERMISSION','FEATURE_ARCHIVED','ENABLER_ARCHIVED','STEPPED_BACK','CHANGES_OUTSTANDING','ORGANISATION_ARCHIVED')),
  constraint ck_fh_sched_rollout_archive_reason check ( archive_reason in ('USER','AUTO','APPLICATION_ARCHIVED','ENVIRONMENT_ARCHIVED')),
  constraint ck_fh_sched_rollout_status_when_archived check ( status_when_archived in ('DRAFT','SCHEDULED','RUNNING','PAUSED','STEPPING_BACK','STEP_BACK_INCOMPLETE','COMPLETED','CANCELLED')),
  constraint pk_fh_sched_rollout primary key (id)
);

create table fh_sched_rollout_change (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_fv_id                      uuid not null,
  fk_tick_id                    uuid,
  change_no                     bigint not null,
  phase                         varchar(10) not null,
  target_id                     uuid,
  change_kind                   varchar(30) not null,
  field                         varchar(20),
  before_v                      clob,
  after_v                       clob,
  fv_version                    bigint,
  when_changed                  timestamp not null,
  undone_at                     timestamp,
  fk_undone_by                  uuid,
  constraint pk_fh_sched_rollout_change primary key (id)
);

create table fh_sched_rollout_editor (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_person_id                  uuid not null,
  fk_added_by                   uuid,
  when_added                    timestamp not null,
  constraint idx_sched_ro_editor_unique unique (fk_rollout_id,fk_person_id),
  constraint pk_fh_sched_rollout_editor primary key (id)
);

create table fh_sched_rollout_fv (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_fv_id                      uuid not null,
  live                          boolean default false not null,
  position_at                   timestamp,
  constraint idx_sched_ro_fv_unique unique (fk_rollout_id,fk_fv_id),
  constraint pk_fh_sched_rollout_fv primary key (id)
);

create table fh_sched_rollout_log (
  id                            uuid not null,
  fk_tick_id                    uuid,
  fk_step_back_id               uuid,
  fv_id                         uuid,
  target_id                     uuid,
  result                        varchar(40) not null,
  message                       varchar(500),
  fv_version                    bigint,
  when_logged                   timestamp not null,
  constraint ck_fh_sched_rollout_log_result check ( result in ('APPLIED','NO_CHANGE','SKIPPED_LOCKED','SKIPPED_ORPHANED','SKIPPED_PAUSED','SKIPPED_ENABLER_ARCHIVED','SKIPPED_NO_PERMISSION','SKIPPED_ORGANISATION_ARCHIVED','SKIPPED_FEATURE_ARCHIVED','SUPERSEDED','FAILED','UNDONE','UNDO_CONFLICT','UNDO_OVERWRITTEN')),
  constraint idx_sched_ro_log_unique unique (fk_tick_id,target_id),
  constraint pk_fh_sched_rollout_log primary key (id)
);

create table fh_sched_rollout_own_hist (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  role_type                     varchar(10) not null,
  fk_from_person                uuid,
  fk_to_person                  uuid,
  fk_by_person                  uuid,
  reason                        varchar(40) not null,
  when_changed                  timestamp not null,
  constraint pk_fh_sched_rollout_own_hist primary key (id)
);

create table fh_sched_rollout_step (
  id                            uuid not null,
  fk_target_id                  uuid not null,
  at_point                      timestamp not null,
  changes                       clob not null,
  upstream_point                timestamp,
  constraint idx_sched_ro_step_unique unique (fk_target_id,at_point),
  constraint pk_fh_sched_rollout_step primary key (id)
);

create table fh_sched_rollout_step_back (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_who                        uuid not null,
  when_started                  timestamp not null,
  when_finished                 timestamp,
  from_at                       timestamp,
  to_at                         timestamp,
  claimed_by                    varchar(100),
  heartbeat_at                  timestamp,
  status_before                 varchar(30) not null,
  overwrite_conflicts           clob,
  outcome                       varchar(20),
  constraint ck_fh_sched_rollout_step_back_status_before check ( status_before in ('DRAFT','SCHEDULED','RUNNING','PAUSED','STEPPING_BACK','STEP_BACK_INCOMPLETE','COMPLETED','CANCELLED')),
  constraint pk_fh_sched_rollout_step_back primary key (id)
);

create table fh_sched_rollout_target (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_fv_id                      uuid not null,
  target_type                   varchar(30) not null,
  strategy_ref                  varchar(100),
  strategy_name                 varchar(255),
  state                         varchar(20) not null,
  warning                       varchar(500),
  when_removed                  timestamp,
  fk_upstream_target            uuid,
  constraint ck_fh_sched_rollout_target_target_type check ( target_type in ('FV_DEFAULT','FV_INLINE','FV_APP_LINK','FV_PORTFOLIO_LINK','FG_VALUE')),
  constraint ck_fh_sched_rollout_target_state check ( state in ('OK','ORPHANED')),
  constraint pk_fh_sched_rollout_target primary key (id)
);

create table fh_sched_rollout_tick (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_organization_id            uuid not null,
  point_at                      timestamp not null,
  generation                    bigint not null,
  fire_at                       timestamp not null,
  tick_kind                     varchar(20) not null,
  run_no                        integer not null,
  claimed_by                    varchar(100),
  claimed_at                    timestamp,
  first_claimed_at              timestamp,
  done_at                       timestamp,
  outcome                       varchar(30),
  undone_at                     timestamp,
  constraint ck_fh_sched_rollout_tick_tick_kind check ( tick_kind in ('POINT','CATCH_UP','FINISH_NOW','RETRY')),
  constraint idx_sched_ro_tick_unique unique (fk_rollout_id,generation,point_at,run_no),
  constraint pk_fh_sched_rollout_tick primary key (id)
);

create table fh_sched_rollout_unlock (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_fv_id                      uuid not null,
  fk_who_decided                uuid not null,
  when_decided                  timestamp not null,
  relock_at_end                 boolean default false not null,
  unlocked_at                   timestamp,
  constraint idx_sched_ro_unlock_unique unique (fk_rollout_id,fk_fv_id),
  constraint pk_fh_sched_rollout_unlock primary key (id)
);

create table fh_sched_rollout_up_hist (
  id                            uuid not null,
  fk_rollout_id                 uuid not null,
  fk_upstream                   uuid not null,
  link_action                   varchar(10) not null,
  upstream_revision             bigint,
  fk_by_person                  uuid,
  when_done                     timestamp not null,
  summary                       clob,
  constraint pk_fh_sched_rollout_up_hist primary key (id)
);

-- apply alter tables
alter table fh_fv_version add column rollout_id uuid;
alter table fh_fv_version add column rollout_point_at timestamp;
alter table fh_fv_version add column rollout_step_back boolean;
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
