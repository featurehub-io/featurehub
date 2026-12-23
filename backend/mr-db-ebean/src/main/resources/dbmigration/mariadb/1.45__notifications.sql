-- apply changes
create table fh_job_lease (
  job_name                      varchar(100) not null,
  holder                        varchar(100) not null,
  lease_until                   datetime(6) not null,
  constraint pk_fh_job_lease primary key (job_name)
);

create table fh_notification (
  id                            varchar(40) not null,
  fk_organization               varchar(40) not null,
  audience                      varchar(30) not null,
  fk_person                     varchar(40),
  fk_portfolio                  varchar(40),
  code                          varchar(100) not null,
  severity                      varchar(20) not null,
  subject_type                  varchar(30) not null,
  subject_id                    varchar(40) not null,
  params                        json,
  dedupe_key                    varchar(255) not null,
  when_resolved                 datetime(6),
  when_created                  datetime(6) not null,
  constraint idx_notification_dedupe unique (dedupe_key),
  constraint pk_fh_notification primary key (id)
);

create table fh_notification_read (
  fk_notification               varchar(40) not null,
  fk_person                     varchar(40) not null,
  when_read                     datetime(6),
  when_dismissed                datetime(6),
  constraint pk_fh_notification_read primary key (fk_notification,fk_person)
);

-- foreign keys and indices
create index ix_fh_notification_fk_organization on fh_notification (fk_organization);
alter table fh_notification add constraint fk_fh_notification_fk_organization foreign key (fk_organization) references fh_organization (id) on delete restrict on update restrict;

create index ix_fh_notification_fk_person on fh_notification (fk_person);
alter table fh_notification add constraint fk_fh_notification_fk_person foreign key (fk_person) references fh_person (id) on delete restrict on update restrict;

create index ix_fh_notification_fk_portfolio on fh_notification (fk_portfolio);
alter table fh_notification add constraint fk_fh_notification_fk_portfolio foreign key (fk_portfolio) references fh_portfolio (id) on delete restrict on update restrict;

create index ix_fh_notification_read_fk_notification on fh_notification_read (fk_notification);
alter table fh_notification_read add constraint fk_fh_notification_read_fk_notification foreign key (fk_notification) references fh_notification (id) on delete restrict on update restrict;

create index ix_fh_notification_read_fk_person on fh_notification_read (fk_person);
alter table fh_notification_read add constraint fk_fh_notification_read_fk_person foreign key (fk_person) references fh_person (id) on delete restrict on update restrict;

create index idx_notification_person on fh_notification (fk_person,when_resolved);
create index idx_notification_portfolio on fh_notification (fk_portfolio,when_resolved);
create index idx_notification_org on fh_notification (fk_organization,audience,when_resolved);
create index idx_notification_subject on fh_notification (subject_id);
