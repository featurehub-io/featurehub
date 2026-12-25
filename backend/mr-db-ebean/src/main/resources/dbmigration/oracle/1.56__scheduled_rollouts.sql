-- apply changes
create table fh_sched_rollout (
  id                            varchar2(40) not null,
  fk_environment_id             varchar2(40) not null,
  fk_organization_id            varchar2(40) not null,
  name                          varchar2(120) not null,
  description                   varchar2(1000),
  time_zone                     varchar2(60) not null,
  status                        varchar2(30) not null,
  paused_at                     timestamp,
  pause_reason                  varchar2(30),
  fk_owner                      varchar2(40) not null,
  fk_created_by                 varchar2(40) not null,
  fk_enabled_by                 varchar2(40),
  fk_who_updated                varchar2(40),
  fk_copied_from                varchar2(40),
  fk_upstream                   varchar2(40),
  config_revision               number(19) not null,
  upstream_revision             number(19),
  position_at                   timestamp,
  generation                    number(19) not null,
  run_revision                  number(19) not null,
  change_count                  number(19) not null,
  enabled_at                    timestamp,
  completed_at                  timestamp,
  cancelled_at                  timestamp,
  archived_at                   timestamp,
  archive_reason                varchar2(30),
  status_when_archived          varchar2(30),
  unarchived_at                 timestamp,
  problems                      clob,
  notice_events                 varchar2(100),
  notices_due                   timestamp,
  fk_relock_by                  varchar2(40),
  when_updated                  timestamp not null,
  when_created                  timestamp not null,
  version                       number(19) not null,
  constraint ck_fh_sched_rollout_status check ( status in ('DRAFT','SCHEDULED','RUNNING','PAUSED','STEPPING_BACK','STEP_BACK_INCOMPLETE','COMPLETED','CANCELLED')),
  constraint ck_fh_schd_rllt_ps_rsn check ( pause_reason in ('USER','MISSED_TICKS','NO_PERMISSION','FEATURE_ARCHIVED','ENABLER_ARCHIVED','STEPPED_BACK','CHANGES_OUTSTANDING','ORGANISATION_ARCHIVED')),
  constraint ck_fh_schd_rllt_rchv_rsn check ( archive_reason in ('USER','AUTO','APPLICATION_ARCHIVED','ENVIRONMENT_ARCHIVED')),
  constraint ck_fh_schd_rllt_stts_whn_rchvd check ( status_when_archived in ('DRAFT','SCHEDULED','RUNNING','PAUSED','STEPPING_BACK','STEP_BACK_INCOMPLETE','COMPLETED','CANCELLED')),
  constraint pk_fh_sched_rollout primary key (id)
);

create table fh_sched_rollout_change (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_fv_id                      varchar2(40) not null,
  fk_tick_id                    varchar2(40),
  change_no                     number(19) not null,
  phase                         varchar2(10) not null,
  target_id                     varchar2(40),
  change_kind                   varchar2(30) not null,
  field                         varchar2(20),
  before_v                      clob,
  after_v                       clob,
  fv_version                    number(19),
  when_changed                  timestamp not null,
  undone_at                     timestamp,
  fk_undone_by                  varchar2(40),
  constraint pk_fh_sched_rollout_change primary key (id)
);

create table fh_sched_rollout_editor (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_person_id                  varchar2(40) not null,
  fk_added_by                   varchar2(40),
  when_added                    timestamp not null,
  constraint idx_sched_ro_editor_unique unique (fk_rollout_id,fk_person_id),
  constraint pk_fh_sched_rollout_editor primary key (id)
);

create table fh_sched_rollout_fv (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_fv_id                      varchar2(40) not null,
  live                          number(1) default 0 not null,
  position_at                   timestamp,
  constraint idx_sched_ro_fv_unique unique (fk_rollout_id,fk_fv_id),
  constraint pk_fh_sched_rollout_fv primary key (id)
);

create table fh_sched_rollout_log (
  id                            varchar2(40) not null,
  fk_tick_id                    varchar2(40),
  fk_step_back_id               varchar2(40),
  fv_id                         varchar2(40),
  target_id                     varchar2(40),
  result                        varchar2(40) not null,
  message                       varchar2(500),
  fv_version                    number(19),
  when_logged                   timestamp not null,
  constraint ck_fh_sched_rollout_log_result check ( result in ('APPLIED','NO_CHANGE','SKIPPED_LOCKED','SKIPPED_ORPHANED','SKIPPED_PAUSED','SKIPPED_ENABLER_ARCHIVED','SKIPPED_NO_PERMISSION','SKIPPED_ORGANISATION_ARCHIVED','SKIPPED_FEATURE_ARCHIVED','SUPERSEDED','FAILED','UNDONE','UNDO_CONFLICT','UNDO_OVERWRITTEN')),
  constraint idx_sched_ro_log_unique unique (fk_tick_id,target_id),
  constraint pk_fh_sched_rollout_log primary key (id)
);

create table fh_sched_rollout_own_hist (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  role_type                     varchar2(10) not null,
  fk_from_person                varchar2(40),
  fk_to_person                  varchar2(40),
  fk_by_person                  varchar2(40),
  reason                        varchar2(40) not null,
  when_changed                  timestamp not null,
  constraint pk_fh_sched_rollout_own_hist primary key (id)
);

create table fh_sched_rollout_step (
  id                            varchar2(40) not null,
  fk_target_id                  varchar2(40) not null,
  at_point                      timestamp not null,
  changes                       clob not null,
  upstream_point                timestamp,
  constraint idx_sched_ro_step_unique unique (fk_target_id,at_point),
  constraint pk_fh_sched_rollout_step primary key (id)
);

create table fh_sched_rollout_step_back (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_who                        varchar2(40) not null,
  when_started                  timestamp not null,
  when_finished                 timestamp,
  from_at                       timestamp,
  to_at                         timestamp,
  claimed_by                    varchar2(100),
  heartbeat_at                  timestamp,
  status_before                 varchar2(30) not null,
  overwrite_conflicts           clob,
  outcome                       varchar2(20),
  constraint ck_fh_schd_rllt_stp_bck_of0bkb check ( status_before in ('DRAFT','SCHEDULED','RUNNING','PAUSED','STEPPING_BACK','STEP_BACK_INCOMPLETE','COMPLETED','CANCELLED')),
  constraint pk_fh_sched_rollout_step_back primary key (id)
);

create table fh_sched_rollout_target (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_fv_id                      varchar2(40) not null,
  target_type                   varchar2(30) not null,
  strategy_ref                  varchar2(100),
  strategy_name                 varchar2(255),
  state                         varchar2(20) not null,
  warning                       varchar2(500),
  when_removed                  timestamp,
  fk_upstream_target            varchar2(40),
  constraint ck_fh_schd_rllt_trgt_trgt_typ check ( target_type in ('FV_DEFAULT','FV_INLINE','FV_APP_LINK','FV_PORTFOLIO_LINK','FG_VALUE')),
  constraint ck_fh_schd_rllt_trgt_stt check ( state in ('OK','ORPHANED')),
  constraint pk_fh_sched_rollout_target primary key (id)
);

create table fh_sched_rollout_tick (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_organization_id            varchar2(40) not null,
  point_at                      timestamp not null,
  generation                    number(19) not null,
  fire_at                       timestamp not null,
  tick_kind                     varchar2(20) not null,
  run_no                        number(10) not null,
  claimed_by                    varchar2(100),
  claimed_at                    timestamp,
  first_claimed_at              timestamp,
  done_at                       timestamp,
  outcome                       varchar2(30),
  undone_at                     timestamp,
  constraint ck_fh_schd_rllt_tck_tck_knd check ( tick_kind in ('POINT','CATCH_UP','FINISH_NOW','RETRY')),
  constraint idx_sched_ro_tick_unique unique (fk_rollout_id,generation,point_at,run_no),
  constraint pk_fh_sched_rollout_tick primary key (id)
);

create table fh_sched_rollout_unlock (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_fv_id                      varchar2(40) not null,
  fk_who_decided                varchar2(40) not null,
  when_decided                  timestamp not null,
  relock_at_end                 number(1) default 0 not null,
  unlocked_at                   timestamp,
  constraint idx_sched_ro_unlock_unique unique (fk_rollout_id,fk_fv_id),
  constraint pk_fh_sched_rollout_unlock primary key (id)
);

create table fh_sched_rollout_up_hist (
  id                            varchar2(40) not null,
  fk_rollout_id                 varchar2(40) not null,
  fk_upstream                   varchar2(40) not null,
  link_action                   varchar2(10) not null,
  upstream_revision             number(19),
  fk_by_person                  varchar2(40),
  when_done                     timestamp not null,
  summary                       clob,
  constraint pk_fh_sched_rollout_up_hist primary key (id)
);

-- apply alter tables
alter table fh_fv_version add rollout_id varchar2(40);
alter table fh_fv_version add rollout_point_at timestamp;
alter table fh_fv_version add rollout_step_back number(1);
-- foreign keys and indices
create index ix_fh_schd_rllt_fk_nvrnmnt_d on fh_sched_rollout (fk_environment_id);
alter table fh_sched_rollout add constraint fk_fh_schd_rllt_fk_nvrnmnt_d foreign key (fk_environment_id) references fh_environment (id);

alter table fh_sched_rollout add constraint fk_fh_sched_rollout_fk_owner foreign key (fk_owner) references fh_person (id);

create index ix_fh_schd_rllt_fk_crtd_by on fh_sched_rollout (fk_created_by);
alter table fh_sched_rollout add constraint fk_fh_schd_rllt_fk_crtd_by foreign key (fk_created_by) references fh_person (id);

alter table fh_sched_rollout add constraint fk_fh_schd_rllt_fk_nbld_by foreign key (fk_enabled_by) references fh_person (id);

create index ix_fh_schd_rllt_fk_wh_pdtd on fh_sched_rollout (fk_who_updated);
alter table fh_sched_rollout add constraint fk_fh_schd_rllt_fk_wh_pdtd foreign key (fk_who_updated) references fh_person (id);

create index ix_fh_schd_rllt_fk_cpd_frm on fh_sched_rollout (fk_copied_from);
alter table fh_sched_rollout add constraint fk_fh_schd_rllt_fk_cpd_frm foreign key (fk_copied_from) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_fk_pstrm on fh_sched_rollout (fk_upstream);
alter table fh_sched_rollout add constraint fk_fh_schd_rllt_fk_pstrm foreign key (fk_upstream) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_fk_rlck_by on fh_sched_rollout (fk_relock_by);
alter table fh_sched_rollout add constraint fk_fh_schd_rllt_fk_rlck_by foreign key (fk_relock_by) references fh_person (id);

create index ix_fh_schd_rllt_chng_fk_rllt_d on fh_sched_rollout_change (fk_rollout_id);
alter table fh_sched_rollout_change add constraint fk_fh_schd_rllt_chng_fk_rllt_d foreign key (fk_rollout_id) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_chng_fk_fv_d on fh_sched_rollout_change (fk_fv_id);

create index ix_fh_schd_rllt_chng_fk_tck_d on fh_sched_rollout_change (fk_tick_id);
alter table fh_sched_rollout_change add constraint fk_fh_schd_rllt_chng_fk_tck_d foreign key (fk_tick_id) references fh_sched_rollout_tick (id);

create index ix_fh_schd_rllt_chng_fk_ndn_by on fh_sched_rollout_change (fk_undone_by);
alter table fh_sched_rollout_change add constraint fk_fh_schd_rllt_chng_fk_ndn_by foreign key (fk_undone_by) references fh_person (id);

create index ix_fh_schd_rllt_dtr_fk_rllt_d on fh_sched_rollout_editor (fk_rollout_id);
alter table fh_sched_rollout_editor add constraint fk_fh_schd_rllt_dtr_fk_rllt_d foreign key (fk_rollout_id) references fh_sched_rollout (id);

alter table fh_sched_rollout_editor add constraint fk_fh_schd_rllt_dtr_fk_prsn_d foreign key (fk_person_id) references fh_person (id);

create index ix_fh_schd_rllt_dtr_fk_ddd_by on fh_sched_rollout_editor (fk_added_by);
alter table fh_sched_rollout_editor add constraint fk_fh_schd_rllt_dtr_fk_ddd_by foreign key (fk_added_by) references fh_person (id);

create index ix_fh_schd_rllt_fv_fk_rllt_d on fh_sched_rollout_fv (fk_rollout_id);
alter table fh_sched_rollout_fv add constraint fk_fh_schd_rllt_fv_fk_rllt_d foreign key (fk_rollout_id) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_fv_fk_fv_d on fh_sched_rollout_fv (fk_fv_id);

create index ix_fh_schd_rllt_lg_fk_tck_d on fh_sched_rollout_log (fk_tick_id);
alter table fh_sched_rollout_log add constraint fk_fh_schd_rllt_lg_fk_tck_d foreign key (fk_tick_id) references fh_sched_rollout_tick (id);

alter table fh_sched_rollout_log add constraint fk_fh_schd_rllt_lg_fk_s_2tqv52 foreign key (fk_step_back_id) references fh_sched_rollout_step_back (id);

alter table fh_sched_rollout_own_hist add constraint fk_fh_schd_rllt_wn_hst__an0zbs foreign key (fk_rollout_id) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_wn_hst__roa2fl on fh_sched_rollout_own_hist (fk_from_person);
alter table fh_sched_rollout_own_hist add constraint fk_fh_schd_rllt_wn_hst__n9ea63 foreign key (fk_from_person) references fh_person (id);

create index ix_fh_schd_rllt_wn_hst__wp42w0 on fh_sched_rollout_own_hist (fk_to_person);
alter table fh_sched_rollout_own_hist add constraint fk_fh_schd_rllt_wn_hst__rlchfu foreign key (fk_to_person) references fh_person (id);

create index ix_fh_schd_rllt_wn_hst__6m0k04 on fh_sched_rollout_own_hist (fk_by_person);
alter table fh_sched_rollout_own_hist add constraint fk_fh_schd_rllt_wn_hst__1i8yjy foreign key (fk_by_person) references fh_person (id);

create index ix_fh_schd_rllt_stp_fk_trgt_d on fh_sched_rollout_step (fk_target_id);
alter table fh_sched_rollout_step add constraint fk_fh_schd_rllt_stp_fk_trgt_d foreign key (fk_target_id) references fh_sched_rollout_target (id);

alter table fh_sched_rollout_step_back add constraint fk_fh_schd_rllt_stp_bck_2n5j7p foreign key (fk_rollout_id) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_stp_bck_fk_wh on fh_sched_rollout_step_back (fk_who);
alter table fh_sched_rollout_step_back add constraint fk_fh_schd_rllt_stp_bck_fk_wh foreign key (fk_who) references fh_person (id);

create index ix_fh_schd_rllt_trgt_fk_rllt_d on fh_sched_rollout_target (fk_rollout_id);
alter table fh_sched_rollout_target add constraint fk_fh_schd_rllt_trgt_fk_rllt_d foreign key (fk_rollout_id) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_trgt_fk_fv_d on fh_sched_rollout_target (fk_fv_id);

create index ix_fh_schd_rllt_trgt_fk_lvk412 on fh_sched_rollout_target (fk_upstream_target);
alter table fh_sched_rollout_target add constraint fk_fh_schd_rllt_trgt_fk_6x9vyo foreign key (fk_upstream_target) references fh_sched_rollout_target (id);

create index ix_fh_schd_rllt_tck_fk_rllt_d on fh_sched_rollout_tick (fk_rollout_id);
alter table fh_sched_rollout_tick add constraint fk_fh_schd_rllt_tck_fk_rllt_d foreign key (fk_rollout_id) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_nlck_fk_rllt_d on fh_sched_rollout_unlock (fk_rollout_id);
alter table fh_sched_rollout_unlock add constraint fk_fh_schd_rllt_nlck_fk_rllt_d foreign key (fk_rollout_id) references fh_sched_rollout (id);


create index ix_fh_schd_rllt_nlck_fk_f7wpnd on fh_sched_rollout_unlock (fk_who_decided);
alter table fh_sched_rollout_unlock add constraint fk_fh_schd_rllt_nlck_fk_a45477 foreign key (fk_who_decided) references fh_person (id);

alter table fh_sched_rollout_up_hist add constraint fk_fh_schd_rllt_p_hst_f_3qdic1 foreign key (fk_rollout_id) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_p_hst_fk_pstrm on fh_sched_rollout_up_hist (fk_upstream);
alter table fh_sched_rollout_up_hist add constraint fk_fh_schd_rllt_p_hst_fk_pstrm foreign key (fk_upstream) references fh_sched_rollout (id);

create index ix_fh_schd_rllt_p_hst_f_2ledtr on fh_sched_rollout_up_hist (fk_by_person);
alter table fh_sched_rollout_up_hist add constraint fk_fh_schd_rllt_p_hst_f_lwm5jp foreign key (fk_by_person) references fh_person (id);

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
