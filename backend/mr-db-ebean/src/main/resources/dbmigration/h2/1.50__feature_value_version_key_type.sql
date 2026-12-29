-- apply alter tables
alter table fh_fv_version add column f_key varchar(255);
alter table fh_fv_version add column v_type varchar(7);
-- apply post alter
alter table fh_fv_version add constraint ck_fh_fv_version_v_type check ( v_type in ('BOOLEAN','STRING','NUMBER','JSON'));
