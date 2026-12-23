-- apply changes
create table fh_directory_group (
  id                            varchar2(40) not null,
  fk_organization               varchar2(40) not null,
  display_name                  varchar2(255) not null,
  external_id                   varchar2(200),
  when_updated                  timestamp not null,
  when_created                  timestamp not null,
  version                       number(19) not null,
  constraint pk_fh_directory_group primary key (id)
);

create table fh_directory_group_member (
  id                            varchar2(40) not null,
  fk_directory_group            varchar2(40) not null,
  fk_person                     varchar2(40) not null,
  constraint idx_directory_member unique (fk_directory_group,fk_person),
  constraint pk_fh_directory_group_member primary key (id)
);

create table fh_scim_group_mapping (
  id                            varchar2(40) not null,
  fk_organization               varchar2(40) not null,
  fk_directory_group            varchar2(40) not null,
  fk_group                      varchar2(40) not null,
  who_created                   varchar2(40),
  when_created                  timestamp not null,
  constraint idx_scim_mapping unique (fk_directory_group,fk_group),
  constraint pk_fh_scim_group_mapping primary key (id)
);

-- apply alter tables
alter table fh_person_group_link add manual number(1) default 1 not null;
-- foreign keys and indices
create index ix_fh_drctry_grp_fk_rgnztn on fh_directory_group (fk_organization);
alter table fh_directory_group add constraint fk_fh_drctry_grp_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

create index ix_fh_drctry_grp_mmbr_f_8fav21 on fh_directory_group_member (fk_directory_group);
alter table fh_directory_group_member add constraint fk_fh_drctry_grp_mmbr_f_mzonab foreign key (fk_directory_group) references fh_directory_group (id) on delete cascade;

alter table fh_directory_group_member add constraint fk_fh_drctry_grp_mmbr_fk_prsn foreign key (fk_person) references fh_person (id) on delete cascade;

create index ix_fh_scm_grp_mppng_fk_rgnztn on fh_scim_group_mapping (fk_organization);
alter table fh_scim_group_mapping add constraint fk_fh_scm_grp_mppng_fk_rgnztn foreign key (fk_organization) references fh_organization (id);

create index ix_fh_scm_grp_mppng_fk__bxb9ky on fh_scim_group_mapping (fk_directory_group);
alter table fh_scim_group_mapping add constraint fk_fh_scm_grp_mppng_fk__7ifhbg foreign key (fk_directory_group) references fh_directory_group (id) on delete cascade;

alter table fh_scim_group_mapping add constraint fk_fh_scm_grp_mppng_fk_grp foreign key (fk_group) references fh_group (id) on delete cascade;

create index idx_directory_group_external on fh_directory_group (fk_organization,external_id);
create index idx_directory_group_name on fh_directory_group (fk_organization,display_name);
create index idx_directory_member_person on fh_directory_group_member (fk_person);
create index idx_scim_mapping_group on fh_scim_group_mapping (fk_group);
