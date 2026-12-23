-- apply changes
create table fh_directory_group (
  id                            varchar(40) not null,
  fk_organization               varchar(40) not null,
  display_name                  varchar(255) not null,
  external_id                   varchar(200),
  when_updated                  datetime(6) not null,
  when_created                  datetime(6) not null,
  version                       bigint not null,
  constraint pk_fh_directory_group primary key (id)
);

create table fh_directory_group_member (
  id                            varchar(40) not null,
  fk_directory_group            varchar(40) not null,
  fk_person                     varchar(40) not null,
  constraint idx_directory_member unique (fk_directory_group,fk_person),
  constraint pk_fh_directory_group_member primary key (id)
);

create table fh_scim_group_mapping (
  id                            varchar(40) not null,
  fk_organization               varchar(40) not null,
  fk_directory_group            varchar(40) not null,
  fk_group                      varchar(40) not null,
  who_created                   varchar(40),
  when_created                  datetime(6) not null,
  constraint idx_scim_mapping unique (fk_directory_group,fk_group),
  constraint pk_fh_scim_group_mapping primary key (id)
);

-- apply alter tables
alter table fh_person_group_link add column manual tinyint(1) default 1 not null;
-- foreign keys and indices
create index ix_fh_directory_group_fk_organization on fh_directory_group (fk_organization);
alter table fh_directory_group add constraint fk_fh_directory_group_fk_organization foreign key (fk_organization) references fh_organization (id) on delete restrict on update restrict;

create index ix_fh_directory_group_member_fk_directory_group on fh_directory_group_member (fk_directory_group);
alter table fh_directory_group_member add constraint fk_fh_directory_group_member_fk_directory_group foreign key (fk_directory_group) references fh_directory_group (id) on delete cascade on update restrict;

alter table fh_directory_group_member add constraint fk_fh_directory_group_member_fk_person foreign key (fk_person) references fh_person (id) on delete cascade on update restrict;

create index ix_fh_scim_group_mapping_fk_organization on fh_scim_group_mapping (fk_organization);
alter table fh_scim_group_mapping add constraint fk_fh_scim_group_mapping_fk_organization foreign key (fk_organization) references fh_organization (id) on delete restrict on update restrict;

create index ix_fh_scim_group_mapping_fk_directory_group on fh_scim_group_mapping (fk_directory_group);
alter table fh_scim_group_mapping add constraint fk_fh_scim_group_mapping_fk_directory_group foreign key (fk_directory_group) references fh_directory_group (id) on delete cascade on update restrict;

alter table fh_scim_group_mapping add constraint fk_fh_scim_group_mapping_fk_group foreign key (fk_group) references fh_group (id) on delete cascade on update restrict;

create index idx_directory_group_external on fh_directory_group (fk_organization,external_id);
create index idx_directory_group_name on fh_directory_group (fk_organization,display_name);
create index idx_directory_member_person on fh_directory_group_member (fk_person);
create index idx_scim_mapping_group on fh_scim_group_mapping (fk_group);
